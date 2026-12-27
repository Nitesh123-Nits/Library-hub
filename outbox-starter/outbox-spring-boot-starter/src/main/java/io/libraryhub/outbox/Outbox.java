package io.libraryhub.outbox;

/** Saves events next to your data. A background relay sends them to Kafka after the commit. */
public interface Outbox {

    /**
     * Must be called in the transaction that changes the data: both are saved, or neither.
     *
     * @return the event ID that consumers use to ignore repeats
     */
    String publish(OutboxMessage message);
}
