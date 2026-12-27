package io.libraryhub.outbox;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.List;

/** SQL for the outbox and lease tables. Apart from {@link #insert}, every method commits on its own. */
class OutboxStore {

    private static final int DELETE_BATCH = 500;
    private static final int MAX_ERROR_LENGTH = 500;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    OutboxStore(DataSource dataSource, PlatformTransactionManager transactionManager) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    void insert(String eventId, OutboxMessage message, String payload, String headersJson, long now) {
        jdbc.update("INSERT INTO outbox_event (event_id, topic, message_key, event_type, payload, headers, created_at_ms,"
                        + " attempts, next_attempt_ms) VALUES (?, ?, ?, ?, ?, ?, ?, 0, 0)",
                eventId, message.topic(), message.key(), message.type(), payload, headersJson, now);
    }

    /** Oldest first, leaving out every event that waits behind a failed one with the same key. */
    List<PendingEvent> due(long now, int limit) {
        return transaction.execute(status -> jdbc.query("SELECT e.* FROM outbox_event e"
                        + " WHERE e.published_at_ms IS NULL AND e.next_attempt_ms <= ?"
                        + " AND NOT EXISTS (SELECT 1 FROM outbox_event f WHERE f.published_at_ms IS NULL AND f.topic = e.topic"
                        + " AND f.message_key = e.message_key AND f.id < e.id AND f.next_attempt_ms > ?)"
                        + " ORDER BY e.id LIMIT ?",
                (rs, row) -> new PendingEvent(rs.getLong("id"), rs.getString("event_id"), rs.getString("topic"),
                        rs.getString("message_key"), rs.getString("event_type"), rs.getString("payload"),
                        rs.getString("headers"), rs.getInt("attempts")), now, now, limit));
    }

    void markPublished(List<PendingEvent> events, long now) {
        transaction.executeWithoutResult(status -> jdbc.batchUpdate(
                "UPDATE outbox_event SET published_at_ms = ?, last_error = NULL WHERE id = ?",
                events.stream().map(event -> new Object[]{now, event.id()}).toList()));
    }

    void markFailed(PendingEvent event, long nextAttempt, String error) {
        String shortened = error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
        transaction.executeWithoutResult(status -> jdbc.update(
                "UPDATE outbox_event SET attempts = attempts + 1, next_attempt_ms = ?, last_error = ? WHERE id = ?",
                nextAttempt, shortened, event.id()));
    }

    /** @return creation time of the oldest unsent event, or null if all are sent */
    Long oldestUnpublished() {
        return jdbc.queryForList("SELECT created_at_ms FROM outbox_event WHERE published_at_ms IS NULL ORDER BY id LIMIT 1", Long.class)
                .stream().findFirst().orElse(null);
    }

    int deletePublishedBefore(long cutoff) {
        int total = 0;
        int deleted;
        do { // small batches keep locks short
            deleted = transaction.execute(status -> {
                List<Object[]> ids = jdbc.query("SELECT id FROM outbox_event WHERE published_at_ms < ? LIMIT " + DELETE_BATCH,
                        (rs, row) -> new Object[]{rs.getLong(1)}, cutoff);
                jdbc.batchUpdate("DELETE FROM outbox_event WHERE id = ?", ids);
                return ids.size();
            });
            total += deleted;
        } while (deleted == DELETE_BATCH);
        return total;
    }

    // ---- lease: only one instance sends at a time, which is what keeps events in order

    void createLeaseIfMissing() {
        try {
            transaction.executeWithoutResult(status ->
                    jdbc.update("INSERT INTO outbox_lease (name, owner, until_ms) VALUES ('relay', '', 0)"));
        } catch (DuplicateKeyException e) {
            // normal: it exists since the first start
        }
    }

    boolean acquireOrRenewLease(String owner, long now, long until) {
        return transaction.execute(status -> jdbc.update(
                "UPDATE outbox_lease SET owner = ?, until_ms = ? WHERE name = 'relay' AND (owner = ? OR until_ms < ?)",
                owner, until, owner, now)) == 1;
    }

    void releaseLease(String owner) {
        transaction.executeWithoutResult(status ->
                jdbc.update("UPDATE outbox_lease SET until_ms = 0, owner = '' WHERE name = 'relay' AND owner = ?", owner));
    }
}
