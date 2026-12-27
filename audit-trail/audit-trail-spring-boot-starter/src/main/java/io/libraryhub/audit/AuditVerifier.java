package io.libraryhub.audit;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** Finds rows that were changed, removed, inserted or reordered outside this library. */
public class AuditVerifier {

    private static final int PAGE = 500;

    private final AuditStore store;
    private final ChainSigner signer;
    private final TransactionTemplate snapshot;

    AuditVerifier(DataSource dataSource, PlatformTransactionManager transactionManager, ChainSigner signer) {
        this.store = new AuditStore(dataSource);
        this.signer = signer;
        this.snapshot = new TransactionTemplate(transactionManager);
        // One consistent view, so rows added while checking are not mistaken for tampering
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.snapshot.setReadOnly(true);
    }

    /** @param sequence the first row that does not fit */
    public record Problem(String chainId, long sequence, String description) {
    }

    /** @return the first problem in this entity's history, or empty if it is intact */
    public Optional<Problem> verify(String entityType, String entityId) {
        return verifyChain(JdbcAuditTrail.chainId(entityType, entityId));
    }

    /** Checks everything. Reads the whole table, so run it off-peak. @return the number of entities checked */
    public long verifyAll(Consumer<Problem> onProblem) {
        long checked = 0;
        String last = "";
        List<String> chains;
        while (!(chains = chainsAfter(last)).isEmpty()) {
            for (String chain : chains) {
                verifyChain(chain).ifPresent(onProblem);
                checked++;
            }
            last = chains.get(chains.size() - 1);
        }
        return checked;
    }

    private List<String> chainsAfter(String chainId) {
        return snapshot.execute(status -> store.chainsAfter(chainId, PAGE));
    }

    private Optional<Problem> verifyChain(String chainId) {
        return snapshot.execute(status -> Optional.ofNullable(firstProblem(chainId)));
    }

    private Problem firstProblem(String chainId) {
        AuditStore.Head head = store.head(chainId);
        long sequence = 0;
        String hash = ChainSigner.FIRST_PREVIOUS_HASH;
        List<AuditRecord> rows;
        while (!(rows = store.after(chainId, sequence, PAGE)).isEmpty()) {
            for (AuditRecord row : rows) {
                sequence++;
                if (row.sequence() != sequence) {
                    return new Problem(chainId, sequence, "row is missing");
                }
                if (!signer.knows(row.keyId())) {
                    return new Problem(chainId, sequence, "signed with unknown key '" + row.keyId() + "'");
                }
                if (!row.previousHash().equals(hash) || !chainId.equals(JdbcAuditTrail.chainId(row.entityType(), row.entityId()))
                        || !signer.matches(row)) {
                    return new Problem(chainId, sequence, "row was changed or replaced");
                }
                hash = row.hash();
            }
        }
        if (head == null) {
            return sequence == 0 ? null : new Problem(chainId, sequence, "chain head is missing");
        }
        if (head.sequence() != sequence || !head.hash().equals(hash)) {
            return new Problem(chainId, sequence + 1, "newest rows are missing, or the chain head was changed");
        }
        return null;
    }
}
