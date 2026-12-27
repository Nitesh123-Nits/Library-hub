package io.libraryhub.audit;

import java.time.Instant;

/**
 * A stored row.
 *
 * @param sequence      position in this entity's history, starting at 1
 * @param changes       JSON of the changed fields: {@code {"limit":{"from":100,"to":200}}}; null if none were given
 * @param keyId         which HMAC key signed the row
 * @param previousHash  hash of the row before it
 */
public record AuditRecord(long sequence, Instant occurredAt, Actor actor, String action, String entityType, String entityId,
                          String reason, String correlationId, String changes, String keyId, String previousHash, String hash) {
}
