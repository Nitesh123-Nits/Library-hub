package io.libraryhub.audit;

/**
 * One thing to record.
 *
 * @param before state before the change, null when created; any object Jackson can serialise
 * @param after  state after the change, null when deleted
 */
public record AuditEvent(String action, String entityType, String entityId, String reason, Object before, Object after) {

    public AuditEvent {
        Checks.text("action", action, 60);
        Checks.text("entity type", entityType, 60);
        Checks.text("entity id", entityId, 128);
        Checks.optionalText("reason", reason, 500);
    }

    /** Something that changes no state, such as a staff member viewing a customer's PAN. */
    public static AuditEvent of(String action, String entityType, String entityId, String reason) {
        return new AuditEvent(action, entityType, entityId, reason, null, null);
    }
}
