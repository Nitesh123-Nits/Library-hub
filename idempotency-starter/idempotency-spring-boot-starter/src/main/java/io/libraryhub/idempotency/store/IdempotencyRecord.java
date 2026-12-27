package io.libraryhub.idempotency.store;

import java.time.Instant;

/**
 * One key and what became of it.
 *
 * @param id          hash of operation, caller and key
 * @param requestHash hash of the request content, to detect a key reused for something else
 * @param owner       the attempt that holds the key; an attempt that lost it can no longer change the record
 * @param lockedUntil after this, an IN_PROGRESS attempt is considered dead
 * @param response    present only when COMPLETED
 */
public record IdempotencyRecord(String id, String operation, String key, String requestHash, Status status,
                                String owner, Instant lockedUntil, StoredResponse response) {

    public enum Status {
        IN_PROGRESS,
        COMPLETED,
        /** Ended with an unknown outcome. Never deleted automatically. */
        INTERRUPTED
    }

    public static IdempotencyRecord started(String id, String operation, String key, String requestHash,
                                            String owner, Instant lockedUntil) {
        return new IdempotencyRecord(id, operation, key, requestHash, Status.IN_PROGRESS, owner, lockedUntil, null);
    }
}
