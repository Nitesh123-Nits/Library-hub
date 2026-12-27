package io.libraryhub.audit;

import java.util.List;

/** Append-only history. There is deliberately no way to change or delete a record. */
public interface AuditTrail {

    /** Records in the current transaction, so the record and the change commit or roll back together. */
    void record(AuditEvent event);

    /**
     * Records in a transaction of its own, which survives a rollback of the caller's. For refused attempts and
     * for reads of sensitive data. Needs a second connection while the caller's transaction is open.
     */
    void recordSeparately(AuditEvent event);

    /** Newest first. Pass {@code Long.MAX_VALUE}, then the last sequence received, to page back in time. */
    List<AuditRecord> history(String entityType, String entityId, long beforeSequence, int limit);
}
