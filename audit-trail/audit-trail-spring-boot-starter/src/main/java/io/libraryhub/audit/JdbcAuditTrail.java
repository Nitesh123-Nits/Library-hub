package io.libraryhub.audit;

import org.slf4j.MDC;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

final class JdbcAuditTrail implements AuditTrail {

    private static final int MAX_CORRELATION_ID = 128;

    private final DataSource dataSource;
    private final AuditStore store;
    private final TransactionTemplate separateTransaction;
    private final ChainSigner signer;
    private final ChangeDetector changeDetector;
    private final ActorResolver actorResolver;
    private final String correlationIdKey;
    private final Clock clock;

    JdbcAuditTrail(DataSource dataSource, PlatformTransactionManager transactionManager, ChainSigner signer,
                   ChangeDetector changeDetector, ActorResolver actorResolver, String correlationIdKey, Clock clock) {
        this.dataSource = dataSource;
        this.store = new AuditStore(dataSource);
        this.separateTransaction = new TransactionTemplate(transactionManager);
        this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.signer = signer;
        this.changeDetector = changeDetector;
        this.actorResolver = actorResolver;
        this.correlationIdKey = correlationIdKey;
        this.clock = clock;
    }

    @Override
    public void record(AuditEvent event) {
        requireTransaction();
        append(event);
    }

    @Override
    public void recordSeparately(AuditEvent event) {
        separateTransaction.executeWithoutResult(status -> append(event));
    }

    @Override
    public List<AuditRecord> history(String entityType, String entityId, long beforeSequence, int limit) {
        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException("limit must be between 1 and 500");
        }
        return store.before(chainId(entityType, entityId), beforeSequence, limit);
    }

    private void append(AuditEvent event) {
        Actor actor = currentActor();
        String changes = changeDetector.changes(changeDetector.freeze(event.before()), changeDetector.freeze(event.after()));
        String chainId = chainId(event.entityType(), event.entityId());
        AuditStore.Head head = store.lockHead(chainId);
        AuditRecord unsigned = new AuditRecord(head.sequence() + 1, Instant.ofEpochMilli(clock.millis()), actor, event.action(),
                event.entityType(), event.entityId(), event.reason(), correlationId(), changes, signer.activeKeyId(), head.hash(), null);
        store.append(chainId, new AuditRecord(unsigned.sequence(), unsigned.occurredAt(), actor, unsigned.action(),
                unsigned.entityType(), unsigned.entityId(), unsigned.reason(), unsigned.correlationId(), changes,
                unsigned.keyId(), unsigned.previousHash(), signer.sign(unsigned)));
    }

    /** Checks this DataSource's own transaction: one on another database would not roll the audit row back. */
    void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || !TransactionSynchronizationManager.hasResource(dataSource)) {
            throw new IllegalStateException("Audited changes need an active transaction on the audit DataSource: add @Transactional");
        }
    }

    private Actor currentActor() {
        Actor actor = AuditScope.current() != null ? AuditScope.current() : actorResolver.currentActor();
        if (actor == null) {
            throw new IllegalStateException("No actor for this audited change: provide an ActorResolver bean, or use AuditScope.runAs in jobs and consumers");
        }
        return actor;
    }

    private String correlationId() {
        String id = MDC.get(correlationIdKey);
        return id == null || id.length() <= MAX_CORRELATION_ID ? id : id.substring(0, MAX_CORRELATION_ID);
    }

    /** A hash, because database collations may treat "abc" and "ABC" as the same ID. */
    static String chainId(String entityType, String entityId) {
        try {
            byte[] bytes = (entityType.length() + ":" + entityType + entityId).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
