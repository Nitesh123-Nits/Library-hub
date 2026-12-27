package io.libraryhub.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The behaviour every supported database must show. */
abstract class AbstractOutboxTest {

    private static final OutboxProperties PROPERTIES = new OutboxProperties(true, Duration.ofMillis(20), 10,
            Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofMinutes(5), 1000, Duration.ofDays(3), Duration.ofDays(30));

    private final TestClock clock = new TestClock();
    private final List<String> sent = Collections.synchronizedList(new ArrayList<>());
    private final Set<String> failingPayloads = ConcurrentHashMap.newKeySet();

    private DataSource dataSource;
    private DataSourceTransactionManager transactions;
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private OutboxStore store;
    private Outbox outbox;
    private JdbcInbox inbox;
    private OutboxRelay relay;

    abstract DataSource dataSource();

    abstract String schema();

    @BeforeEach
    void setUp() {
        dataSource = dataSource();
        jdbc = new JdbcTemplate(dataSource);
        List.of("outbox_event", "outbox_lease", "inbox_event", "effect").forEach(table -> jdbc.execute("DROP TABLE IF EXISTS " + table));
        ResourceDatabasePopulator schema = new ResourceDatabasePopulator(new ClassPathResource(schema()));
        schema.setSqlScriptEncoding(StandardCharsets.UTF_8.name());
        schema.execute(dataSource);
        jdbc.execute("CREATE TABLE effect (id VARCHAR(20) NOT NULL PRIMARY KEY)");
        transactions = new DataSourceTransactionManager(dataSource);
        transaction = new TransactionTemplate(transactions);
        store = new OutboxStore(dataSource, transactions);
        store.createLeaseIfMissing();
        store.createLeaseIfMissing();
        outbox = new JdbcOutbox(dataSource, store, new ObjectMapper(), PROPERTIES.maxPayloadBytes(), clock);
        inbox = new JdbcInbox(dataSource, transactions, clock);
        relay = relay();
    }

    private OutboxRelay relay() {
        return new OutboxRelay(store, event -> {
            if (failingPayloads.contains(event.payload())) {
                return CompletableFuture.failedFuture(new IllegalStateException("broker says no"));
            }
            sent.add(event.payload());
            return CompletableFuture.completedFuture(null);
        }, PROPERTIES, clock);
    }

    // ---- outbox

    @Test
    void anEventIsSentOnlyIfItsTransactionCommits() {
        publish("L-1", "committed");
        transaction.executeWithoutResult(status -> {
            outbox.publish(new OutboxMessage("loans", "L-1", "TYPE", "rolled back"));
            status.setRollbackOnly();
        });
        drain();
        assertThat(sent).isEqualTo(List.of("\"committed\""));
        assertThat(store.oldestUnpublished()).isNull();
    }

    @Test
    void refusesWhatCouldNeverBeSentOrKeptConsistent() {
        assertThatThrownBy(() -> outbox.publish(new OutboxMessage("loans", "L-1", "TYPE", 1))).hasMessageContaining("active transaction");
        assertThatThrownBy(() -> publish("L-1", "x".repeat(1000))).hasMessageContaining("max-payload-bytes");
        assertThatThrownBy(() -> new OutboxMessage("bad topic", "k", "t", 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboxMessage("t", " ", "t", 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keepsContentIntact() {
        transaction.executeWithoutResult(status ->
                outbox.publish(new OutboxMessage("loans", "L-1", "TYPE", Map.of("name", "आशा 🙂"), Map.of("tenant", "a"))));
        List<PendingEvent> events = store.due(clock.millis(), 10);
        assertThat(events.get(0).payload()).isEqualTo("{\"name\":\"आशा 🙂\"}");
        assertThat(events.get(0).headersJson()).isEqualTo("{\"tenant\":\"a\"}");
        assertThat(events.get(0).eventId()).hasSize(36);
    }

    @Test
    void sendsEveryKeyInOrderAcrossBatches() {
        for (int i = 0; i < 35; i++) {
            publish("L-" + i % 3, "L-" + i % 3 + ":" + i);
        }
        drain();
        assertThat(sent).hasSize(35);
        for (int key = 0; key < 3; key++) {
            String prefix = "\"L-" + key + ":";
            List<Integer> order = sent.stream().filter(p -> p.startsWith(prefix))
                    .map(p -> Integer.valueOf(p.substring(prefix.length(), p.length() - 1))).toList();
            assertThat(order).isEqualTo(order.stream().sorted().toList());
        }
    }

    @Test
    void aFailedEventHoldsBackOnlyItsOwnKey() {
        failingPayloads.add("\"a1\"");
        publish("A", "a1");
        for (int i = 2; i < 15; i++) { // more than one batch waits behind the failed event
            publish("A", "a" + i);
        }
        publish("B", "b1");
        drain();
        assertThat(sent).isEqualTo(List.of("\"b1\""));
        assertThat(jdbc.queryForObject("SELECT last_error FROM outbox_event WHERE attempts = 1", String.class)).contains("broker says no");

        failingPayloads.clear();
        drain();
        assertThat(sent).as("still waiting").hasSize(1);
        clock.advance(Duration.ofSeconds(2));
        drain();
        assertThat(sent).hasSize(15);
        assertThat(sent.subList(1, 4)).isEqualTo(List.of("\"a1\"", "\"a2\"", "\"a3\""));
    }

    @Test
    void retriesForEverWithGrowingPauses() {
        failingPayloads.add("\"a\"");
        publish("A", "a");
        for (int i = 0; i < 40; i++) {
            relay.relayOnce();
            clock.advance(Duration.ofMinutes(6));
        }
        assertThat(jdbc.queryForObject("SELECT attempts FROM outbox_event", Integer.class)).isEqualTo(40);
        failingPayloads.clear();
        drain();
        assertThat(sent).hasSize(1);
    }

    @Test
    void onlyOneRelaySendsUntilItsLeaseEnds() {
        relay.relayOnce();
        OutboxRelay second = relay();
        publish("A", "a");
        second.relayOnce();
        assertThat(sent).isEmpty();
        clock.advance(Duration.ofSeconds(6)); // the first one died
        second.relayOnce();
        assertThat(sent).hasSize(1);
    }

    @Test
    void severalInstancesSendEverythingOnceAndHandOverOnShutdown() throws Exception {
        List<OutboxRelay> relays = List.of(relay(), relay(), relay());
        relays.forEach(OutboxRelay::start);
        for (int i = 0; i < 60; i++) {
            publish("K-" + i % 5, "p" + i);
            if (i == 30) {
                relays.get(0).stop();
                relays.get(1).stop();
            }
        }
        for (int i = 0; i < 200 && sent.size() < 60; i++) {
            Thread.sleep(50);
        }
        relays.get(2).stop();
        assertThat(sent).hasSize(60);
        assertThat(Set.copyOf(sent)).hasSize(60);
    }

    @Test
    void cleanupKeepsUnsentEvents() {
        publish("A", "sent");
        drain();
        publish("A", "unsent");
        assertThat(store.deletePublishedBefore(clock.millis() - 60_000)).isZero();
        clock.advance(Duration.ofDays(1));
        assertThat(store.deletePublishedBefore(clock.millis() - 60_000)).isEqualTo(1);
        assertThat(store.oldestUnpublished()).isNotNull();
    }

    // ---- inbox

    @Test
    void anEventIsHandledOncePerConsumer() {
        assertThat(inbox.processOnce("ledger", "e-1", () -> effect("1"))).isTrue();
        assertThat(inbox.processOnce("ledger", "e-1", () -> effect("2"))).isFalse();
        assertThat(inbox.processOnce("sms", "e-1", () -> effect("3"))).isTrue();
        assertThat(inbox.processOnce("ledger", "E-1", () -> effect("4"))).isTrue();
        assertThat(effects()).isEqualTo(3);
    }

    @Test
    void failedWorkIsUndoneAndTriedAgain() {
        assertThatThrownBy(() -> inbox.processOnce("ledger", "e-1", () -> {
            effect("1");
            throw new IllegalStateException("boom");
        })).hasMessage("boom");
        assertThat(effects()).isZero();
        assertThat(inbox.processOnce("ledger", "e-1", () -> effect("1"))).isTrue();
    }

    /** It must not be mistaken for a repeated event and silently skipped. */
    @Test
    void aDuplicateKeyInTheWorkItselfIsAnError() {
        effect("1");
        assertThatThrownBy(() -> inbox.processOnce("ledger", "e-1", () -> effect("1"))).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void refusesToJoinAnotherTransaction() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> inbox.processOnce("ledger", "e-1", () -> {
        }))).hasMessageContaining("its own transaction");
    }

    @Test
    void simultaneousDeliveriesRunTheWorkOnce() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            CyclicBarrier barrier = new CyclicBarrier(8);
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    int handled = 0;
                    for (int event = 0; event < 20; event++) {
                        barrier.await();
                        handled += inbox.processOnce("ledger", "race-" + event, runs::incrementAndGet) ? 1 : 0;
                    }
                    return handled;
                }));
            }
            int handled = 0;
            for (Future<Integer> future : futures) {
                handled += future.get();
            }
            assertThat(handled).isEqualTo(20);
            assertThat(runs.get()).isEqualTo(20);
        } finally {
            pool.shutdownNow();
        }
    }

    private void publish(String key, Object payload) {
        transaction.executeWithoutResult(status -> outbox.publish(new OutboxMessage("loans", key, "TYPE", payload)));
    }

    private void drain() {
        while (relay.relayOnce()) {
            Thread.onSpinWait();
        }
    }

    private void effect(String id) {
        jdbc.update("INSERT INTO effect (id) VALUES (?)", id);
    }

    private int effects() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM effect", Integer.class);
    }

    /** Real time plus whatever a test adds. */
    private static final class TestClock extends Clock {
        private volatile Duration offset = Duration.ZERO;

        void advance(Duration duration) {
            offset = offset.plus(duration);
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(offset);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
