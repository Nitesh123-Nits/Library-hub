package io.libraryhub.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.libraryhub.audit.AuditVerifier.Problem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The behaviour every supported database must show. */
abstract class AbstractAuditTrailTest {

    private DataSource dataSource;
    private JdbcTemplate jdbc;
    private DataSourceTransactionManager transactions;
    private TransactionTemplate transaction;
    private AuditTrail trail;
    private AuditVerifier verifier;

    abstract DataSource dataSource();

    abstract String schema();

    @BeforeEach
    void setUp() {
        dataSource = dataSource();
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS audit_log");
        jdbc.execute("DROP TABLE IF EXISTS audit_chain");
        ResourceDatabasePopulator schema = new ResourceDatabasePopulator(new ClassPathResource(schema()));
        schema.setSqlScriptEncoding(StandardCharsets.UTF_8.name());
        schema.execute(dataSource);
        transactions = new DataSourceTransactionManager(dataSource);
        transaction = new TransactionTemplate(transactions);
        use(AuditTrailFixture.signer());
    }

    private void use(ChainSigner signer) {
        trail = new JdbcAuditTrail(dataSource, transactions, signer, new ChangeDetector(new ObjectMapper(), signer::fingerprint),
                () -> Actor.operationsUser("ops-7"), "traceId", Clock.systemUTC());
        verifier = new AuditVerifier(dataSource, transactions, signer);
    }

    @Test
    void storesTheWholeStory() {
        MDC.put("traceId", "t-1");
        try {
            inTransaction(() -> trail.record(new AuditEvent("LIMIT_CHANGED", "LOAN", "L-1", "ग्राहक का अनुरोध 🙂",
                    Map.of("limit", 100), Map.of("limit", 200))));
        } finally {
            MDC.clear();
        }
        AuditRecord row = trail.history("LOAN", "L-1", Long.MAX_VALUE, 10).get(0);
        assertThat(row.sequence()).isEqualTo(1);
        assertThat(row.actor()).isEqualTo(Actor.operationsUser("ops-7"));
        assertThat(row.reason()).isEqualTo("ग्राहक का अनुरोध 🙂");
        assertThat(row.correlationId()).isEqualTo("t-1");
        assertThat(row.changes()).isEqualTo("{\"limit\":{\"from\":100,\"to\":200}}");
        assertThat(verifier.verify("LOAN", "L-1")).isEmpty();
    }

    @Test
    void rollsBackWithTheChangeUnlessRecordedSeparately() {
        transaction.executeWithoutResult(status -> {
            trail.record(event("L-1"));
            trail.recordSeparately(event("L-2"));
            status.setRollbackOnly();
        });
        assertThat(trail.history("LOAN", "L-1", Long.MAX_VALUE, 10)).isEmpty();
        assertThat(trail.history("LOAN", "L-2", Long.MAX_VALUE, 10)).hasSize(1);
    }

    @Test
    void refusesToRecordOutsideATransaction() {
        assertThatThrownBy(() -> trail.record(event("L-1"))).hasMessageContaining("active transaction");
    }

    @Test
    void historyPagesNewestFirst() {
        record("L-1", 5);
        assertThat(sequences(trail.history("LOAN", "L-1", Long.MAX_VALUE, 2))).isEqualTo(List.of(5L, 4L));
        assertThat(sequences(trail.history("LOAN", "L-1", 4, 2))).isEqualTo(List.of(3L, 2L));
    }

    @Test
    void idsThatDifferOnlyByCaseHaveSeparateHistories() {
        record("abc", 1);
        record("ABC", 1);
        assertThat(trail.history("LOAN", "abc", Long.MAX_VALUE, 10)).hasSize(1);
    }

    @Test
    void simultaneousChangesFormOneUnbrokenChain() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                String own = "own-" + i;
                futures.add(pool.submit(() -> {
                    for (int n = 0; n < 20; n++) {
                        record("shared", 1);
                        record(own + "-" + n, 1); // new chains, created side by side
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(trail.history("LOAN", "shared", Long.MAX_VALUE, 1).get(0).sequence()).isEqualTo(160);
        assertThat(problems()).isEmpty();
    }

    @Test
    void verifierFindsEveryKindOfTampering() {
        assertTamperingFound("UPDATE audit_log SET actor_id = 'someone-else' WHERE sequence_no = 2", 2);
        assertTamperingFound("UPDATE audit_log SET reason = '' WHERE sequence_no = 2", 2);
        assertTamperingFound("UPDATE audit_log SET occurred_at_ms = occurred_at_ms + 1 WHERE sequence_no = 1", 1);
        assertTamperingFound("DELETE FROM audit_log WHERE sequence_no = 2", 2);
        assertTamperingFound("DELETE FROM audit_log WHERE sequence_no = 3", 3);
        assertTamperingFound("DELETE FROM audit_chain", 3);
        assertTamperingFound("UPDATE audit_chain SET last_sequence = 9", 4);
    }

    private void assertTamperingFound(String sql, long expectedSequence) {
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM audit_chain");
        record("L-1", 3);
        assertThat(problems()).isEmpty();
        jdbc.update(sql);
        List<Problem> problems = problems();
        assertThat(problems).as(sql).hasSize(1);
        assertThat(problems.get(0).sequence()).as(sql).isEqualTo(expectedSequence);
    }

    @Test
    void oldRowsStillVerifyAfterTheKeyChanges() {
        record("L-1", 1);
        use(new ChainSigner(Map.of("k1", AuditTrailFixture.SECRET_1, "k2", AuditTrailFixture.SECRET_2), "k2"));
        record("L-1", 1);
        assertThat(verifier.verify("LOAN", "L-1")).isEmpty();

        use(new ChainSigner(Map.of("k2", AuditTrailFixture.SECRET_2), "k2"));
        assertThat(verifier.verify("LOAN", "L-1").orElseThrow().description()).contains("unknown key");
    }

    private void record(String loanId, int times) {
        for (int i = 0; i < times; i++) {
            inTransaction(() -> trail.record(event(loanId)));
        }
    }

    private static AuditEvent event(String loanId) {
        return AuditEvent.of("VIEWED", "LOAN", loanId, null);
    }

    private void inTransaction(Runnable work) {
        transaction.executeWithoutResult(status -> work.run());
    }

    private List<Problem> problems() {
        List<Problem> problems = new ArrayList<>();
        assertThat(verifier.verifyAll(problems::add)).isPositive();
        return problems;
    }

    private static List<Long> sequences(List<AuditRecord> rows) {
        return rows.stream().map(AuditRecord::sequence).toList();
    }
}
