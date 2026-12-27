package io.libraryhub.idempotency.store;

import io.libraryhub.idempotency.store.IdempotencyRecord.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** The behaviour every supported database must show. */
abstract class AbstractJdbcStoreTest {

    private static final Instant LATER = Instant.now().plusSeconds(3600);
    private static final StoredResponse RESPONSE = new StoredResponse(201, "application/json", "/orders/1", "{\"é\":1}".getBytes());

    private DataSource dataSource;
    private JdbcIdempotencyStore store;

    abstract DataSource dataSource();

    abstract String schema();

    @BeforeEach
    void setUp() {
        dataSource = dataSource();
        new JdbcTemplate(dataSource).execute("DROP TABLE IF EXISTS idempotency_record");
        new ResourceDatabasePopulator(new ClassPathResource(schema())).execute(dataSource);
        store = new JdbcIdempotencyStore(dataSource, "idempotency_record", Clock.systemUTC());
    }

    @Test
    void storesAndReturnsTheResponse() {
        assertThat(store.insertOrFind(record("k", "a"))).isEmpty();
        assertThat(store.complete("k", "a", RESPONSE)).isTrue();

        IdempotencyRecord found = store.insertOrFind(record("k", "b")).orElseThrow();
        assertThat(found.status()).isEqualTo(Status.COMPLETED);
        assertThat(found.requestHash().trim()).isEqualTo("hash");
        assertThat(found.response().status()).isEqualTo(201);
        assertThat(found.response().location()).isEqualTo("/orders/1");
        assertThat(found.response().body()).isEqualTo(RESPONSE.body());
    }

    @Test
    void onlyTheOwnerCanChangeARecordAndOnlyOnce() {
        store.insertOrFind(record("k", "a"));
        assertThat(store.complete("k", "b", RESPONSE)).isFalse();
        assertThat(store.interrupt("k", "b")).isFalse();
        assertThat(store.release("k", "b")).isFalse();
        assertThat(store.complete("k", "a", RESPONSE)).isTrue();
        assertThat(store.interrupt("k", "a")).isFalse();
        assertThat(store.release("k", "a")).isFalse();
        assertThat(store.takeOver(record("k", "a"), "c", LATER)).isFalse();
    }

    @Test
    void anAttemptThatLostItsKeyCannotOverwriteTheNewOne() {
        IdempotencyRecord first = record("k", "slow");
        store.insertOrFind(first);
        assertThat(store.takeOver(first, "fast", LATER)).isTrue();
        assertThat(store.takeOver(first, "late", LATER)).isFalse();
        assertThat(store.complete("k", "slow", RESPONSE)).isFalse();
        assertThat(store.complete("k", "fast", RESPONSE)).isTrue();
    }

    @Test
    void oneOfManySimultaneousRequestsWins() throws Exception {
        for (int round = 0; round < 20; round++) {
            String id = "race-" + round;
            List<Optional<IdempotencyRecord>> results = simultaneously(16,
                    () -> store.insertOrFind(record(id, UUID.randomUUID().toString())));
            assertThat(results.stream().filter(Optional::isEmpty).count()).isEqualTo(1);
        }
    }

    /** Deletes racing with inserts are what makes InnoDB deadlock. */
    @Test
    void releasingWhileOthersInsertNeverLetsTwoRunTogether() throws Exception {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger overlaps = new AtomicInteger();
        AtomicInteger runs = new AtomicInteger();
        simultaneously(8, () -> {
            for (int i = 0; i < 50; i++) {
                String owner = UUID.randomUUID().toString();
                boolean acquired;
                try {
                    acquired = store.insertOrFind(record("contended", owner)).isEmpty();
                } catch (DataAccessException e) {
                    continue; // reported to the client as "not started, retry"
                }
                if (acquired) {
                    if (running.incrementAndGet() > 1) {
                        overlaps.incrementAndGet();
                    }
                    runs.incrementAndGet();
                    running.decrementAndGet();
                    while (true) {
                        try {
                            assertThat(store.release("contended", owner)).isTrue();
                            break;
                        } catch (PessimisticLockingFailureException e) {
                            Thread.onSpinWait();
                        }
                    }
                }
            }
            return null;
        });
        assertThat(overlaps.get()).isZero();
        assertThat(runs.get()).isPositive();
    }

    @Test
    void theKeyStaysTakenWhenTheApplicationTransactionRollsBack() {
        new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(status -> {
            store.insertOrFind(record("k", "a"));
            status.setRollbackOnly();
        });
        assertThat(store.insertOrFind(record("k", "b"))).isPresent();
    }

    @Test
    void cleanupKeepsRecordsWithAnUnknownOutcome() {
        for (int i = 0; i < 1200; i++) {
            store.insertOrFind(record("done-" + i, "a"));
            store.complete("done-" + i, "a", RESPONSE);
        }
        store.insertOrFind(record("running", "a"));
        store.insertOrFind(record("unknown", "a"));
        store.interrupt("unknown", "a");

        assertThat(store.deleteCompletedBefore(Instant.now().minusSeconds(60))).isZero();
        assertThat(store.deleteCompletedBefore(LATER)).isEqualTo(1200);
        assertThat(new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM idempotency_record", Integer.class)).isEqualTo(2);
    }

    private static IdempotencyRecord record(String id, String owner) {
        return IdempotencyRecord.started(id, "POST /orders", "key", "hash", owner, LATER);
    }

    private static <T> List<T> simultaneously(int threads, Callable<T> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CyclicBarrier barrier = new CyclicBarrier(threads);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await();
                    return work.call();
                }));
            }
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
