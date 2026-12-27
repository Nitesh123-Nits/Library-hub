package io.libraryhub.audit;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/** SQL for the two tables. Always used inside a transaction. */
final class AuditStore {

    /** The newest row of an entity's chain. Locking it makes changes to one entity's history take turns. */
    record Head(long sequence, String hash) {
    }

    private static final RowMapper<AuditRecord> ROW = (rs, n) -> new AuditRecord(rs.getLong("sequence_no"),
            Instant.ofEpochMilli(rs.getLong("occurred_at_ms")),
            new Actor(Actor.Type.valueOf(rs.getString("actor_type")), rs.getString("actor_id")), rs.getString("action"),
            rs.getString("entity_type"), rs.getString("entity_id"), rs.getString("reason"), rs.getString("correlation_id"),
            rs.getString("changes"), rs.getString("key_id"), rs.getString("previous_hash"), rs.getString("hash"));

    private final JdbcTemplate jdbc;
    private volatile String openChainSql;

    AuditStore(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    Head lockHead(String chainId) {
        // An upsert takes the exclusive lock at once. Insert, fail, then SELECT FOR UPDATE would deadlock on InnoDB.
        jdbc.update(openChainSql(), chainId, ChainSigner.FIRST_PREVIOUS_HASH);
        return jdbc.queryForObject("SELECT last_sequence, last_hash FROM audit_chain WHERE chain_id = ? FOR UPDATE",
                (rs, n) -> new Head(rs.getLong(1), rs.getString(2)), chainId);
    }

    void append(String chainId, AuditRecord row) {
        jdbc.update("INSERT INTO audit_log (chain_id, sequence_no, occurred_at_ms, actor_type, actor_id, action, entity_type,"
                        + " entity_id, reason, correlation_id, changes, key_id, previous_hash, hash)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                chainId, row.sequence(), row.occurredAt().toEpochMilli(), row.actor().type().name(), row.actor().id(),
                row.action(), row.entityType(), row.entityId(), row.reason(), row.correlationId(), row.changes(),
                row.keyId(), row.previousHash(), row.hash());
        jdbc.update("UPDATE audit_chain SET last_sequence = ?, last_hash = ? WHERE chain_id = ?", row.sequence(), row.hash(), chainId);
    }

    List<AuditRecord> before(String chainId, long sequence, int limit) {
        return jdbc.query("SELECT * FROM audit_log WHERE chain_id = ? AND sequence_no < ? ORDER BY sequence_no DESC LIMIT ?",
                ROW, chainId, sequence, limit);
    }

    List<AuditRecord> after(String chainId, long sequence, int limit) {
        return jdbc.query("SELECT * FROM audit_log WHERE chain_id = ? AND sequence_no > ? ORDER BY sequence_no LIMIT ?",
                ROW, chainId, sequence, limit);
    }

    Head head(String chainId) {
        return jdbc.query("SELECT last_sequence, last_hash FROM audit_chain WHERE chain_id = ?",
                (rs, n) -> new Head(rs.getLong(1), rs.getString(2)), chainId).stream().findFirst().orElse(null);
    }

    /** Chains in ID order, including any whose head row has been removed. */
    List<String> chainsAfter(String chainId, int limit) {
        return jdbc.queryForList("SELECT chain_id FROM (SELECT chain_id FROM audit_chain WHERE chain_id > ?"
                        + " UNION SELECT chain_id FROM audit_log WHERE chain_id > ? AND sequence_no = 1) chains"
                        + " ORDER BY chain_id LIMIT ?", String.class, chainId, chainId, limit);
    }

    private String openChainSql() {
        if (openChainSql == null) {
            String database = jdbc.execute((ConnectionCallback<String>) connection ->
                    connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT));
            openChainSql = "INSERT INTO audit_chain (chain_id, last_sequence, last_hash) VALUES (?, 0, ?) "
                    + (database.contains("postgresql")
                    ? "ON CONFLICT (chain_id) DO UPDATE SET last_sequence = audit_chain.last_sequence"
                    : "ON DUPLICATE KEY UPDATE last_sequence = last_sequence");
        }
        return openChainSql;
    }
}
