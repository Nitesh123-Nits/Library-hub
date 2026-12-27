package io.libraryhub.idempotency.store;

import java.time.Instant;
import java.util.Optional;

/**
 * Every method commits on its own, whatever transaction the caller is in. Changes apply only while
 * {@code owner} still holds the record; they return false otherwise.
 */
public interface IdempotencyStore {

    /** Atomically inserts the record. Returns empty on success, or the record that was already there. */
    Optional<IdempotencyRecord> insertOrFind(IdempotencyRecord record);

    /** Hands an unfinished record to a new attempt. Only one of several competing attempts succeeds. */
    boolean takeOver(IdempotencyRecord unfinished, String newOwner, Instant lockedUntil);

    boolean complete(String id, String owner, StoredResponse response);

    boolean interrupt(String id, String owner);

    /** Forgets the key, so that it can be used again. */
    boolean release(String id, String owner);

    /** Deletes COMPLETED records only. Unfinished ones may hide money that moved, so a person must decide. */
    int deleteCompletedBefore(Instant cutoff);
}
