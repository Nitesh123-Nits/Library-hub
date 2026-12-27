package io.libraryhub.idempotency.store;

import io.libraryhub.idempotency.store.IdempotencyRecord.Status;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** Relies on the primary key to let exactly one of several simultaneous requests through. */
public class JdbcIdempotencyStore implements IdempotencyStore {

    private static final int MAX_ATTEMPTS = 5;
    private static final int DELETE_BATCH = 500;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final String table;

    public JdbcIdempotencyStore(DataSource dataSource, String table, Clock clock) {
        // Spring ties transactions to the DataSource object. A separate wrapper keeps these writes out of any
        // transaction the application has open: if that one rolls back, the key must still be taken.
        DataSource independent = new DelegatingDataSource(dataSource);
        this.jdbc = new JdbcTemplate(independent);
        this.transaction = new TransactionTemplate(new DataSourceTransactionManager(independent));
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.table = table;
        this.clock = clock;
    }

    @Override
    public Optional<IdempotencyRecord> insertOrFind(IdempotencyRecord record) {
        for (int attempt = 1; ; attempt++) {
            try {
                inTransaction(() -> insert(record));
                return Optional.empty();
            } catch (DuplicateKeyException e) {
                // Read in a new transaction: the failed one is of no further use
                Optional<IdempotencyRecord> existing = inTransaction(() -> find(record.id()));
                if (existing.isPresent()) {
                    return existing;
                }
                // Released between the two statements: try again
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            } catch (PessimisticLockingFailureException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private int insert(IdempotencyRecord record) {
        return jdbc.update("INSERT INTO " + table + " (id, operation, idempotency_key, request_hash, status, owner,"
                        + " locked_until_ms, created_at_ms) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                record.id(), record.operation(), record.key(), record.requestHash(), Status.IN_PROGRESS.name(),
                record.owner(), record.lockedUntil().toEpochMilli(), clock.millis());
    }

    private Optional<IdempotencyRecord> find(String id) {
        return jdbc.query("SELECT * FROM " + table + " WHERE id = ?", (rs, row) -> map(rs), id).stream().findFirst();
    }

    private static IdempotencyRecord map(ResultSet rs) throws SQLException {
        Status status = Status.valueOf(rs.getString("status"));
        StoredResponse response = status != Status.COMPLETED ? null : new StoredResponse(rs.getInt("response_status"),
                rs.getString("response_content_type"), rs.getString("response_location"), rs.getBytes("response_body"));
        return new IdempotencyRecord(rs.getString("id"), rs.getString("operation"), rs.getString("idempotency_key"),
                rs.getString("request_hash"), status, rs.getString("owner"),
                Instant.ofEpochMilli(rs.getLong("locked_until_ms")), response);
    }

    @Override
    public boolean takeOver(IdempotencyRecord unfinished, String newOwner, Instant lockedUntil) {
        return changesOne("UPDATE " + table + " SET owner = ?, locked_until_ms = ?, status = 'IN_PROGRESS'"
                        + " WHERE id = ? AND owner = ? AND status <> 'COMPLETED'",
                newOwner, lockedUntil.toEpochMilli(), unfinished.id(), unfinished.owner());
    }

    @Override
    public boolean complete(String id, String owner, StoredResponse response) {
        return changesOne("UPDATE " + table + " SET status = 'COMPLETED', response_status = ?, response_content_type = ?,"
                        + " response_location = ?, response_body = ?, completed_at_ms = ?"
                        + " WHERE id = ? AND owner = ? AND status = 'IN_PROGRESS'",
                response.status(), response.contentType(), response.location(), response.body(), clock.millis(), id, owner);
    }

    @Override
    public boolean interrupt(String id, String owner) {
        return changesOne("UPDATE " + table + " SET status = 'INTERRUPTED' WHERE id = ? AND owner = ? AND status = 'IN_PROGRESS'",
                id, owner);
    }

    @Override
    public boolean release(String id, String owner) {
        return changesOne("DELETE FROM " + table + " WHERE id = ? AND owner = ? AND status = 'IN_PROGRESS'", id, owner);
    }

    @Override
    public int deleteCompletedBefore(Instant cutoff) {
        int total = 0;
        int deleted;
        do { // small batches, so live requests never wait behind one large delete
            deleted = inTransaction(() -> {
                List<Object[]> ids = jdbc.query("SELECT id FROM " + table
                                + " WHERE status = 'COMPLETED' AND completed_at_ms < ? ORDER BY completed_at_ms LIMIT " + DELETE_BATCH,
                        (rs, row) -> new Object[]{rs.getString("id")}, cutoff.toEpochMilli());
                jdbc.batchUpdate("DELETE FROM " + table + " WHERE id = ? AND status = 'COMPLETED'", ids);
                return ids.size();
            });
            total += deleted;
        } while (deleted == DELETE_BATCH);
        return total;
    }

    private boolean changesOne(String sql, Object... arguments) {
        return inTransaction(() -> jdbc.update(sql, arguments)) == 1;
    }

    private <T> T inTransaction(Supplier<T> work) {
        return transaction.execute(status -> work.get());
    }
}
