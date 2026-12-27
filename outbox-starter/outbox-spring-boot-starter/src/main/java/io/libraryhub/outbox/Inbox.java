package io.libraryhub.outbox;

/** Lets a consumer ignore events it has already handled. Kafka can deliver any event more than once. */
public interface Inbox {

    /**
     * Runs the work and remembers the event in one new transaction. If the work fails, the event is not remembered,
     * and the next delivery tries again.
     *
     * <p>Only database changes are protected. A call to another system inside the work can still happen twice.
     *
     * @param consumer stable name of this consumer; each consumer handles each event once
     * @return false if the event had already been handled, so the work did not run
     */
    boolean processOnce(String consumer, String eventId, Runnable work);
}
