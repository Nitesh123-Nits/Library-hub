package io.libraryhub.audit;

/** Supplies the state of one entity type. Called before and after an {@link Audited} method, in its transaction. */
public interface AuditSource {

    String entityType();

    /**
     * @return the fields worth auditing, as a DTO rather than a JPA entity; null if it does not exist
     */
    Object snapshot(String entityId);
}
