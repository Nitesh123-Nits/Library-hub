package io.libraryhub.outbox;

/** A saved event that is due to be sent. */
record PendingEvent(long id, String eventId, String topic, String key, String type, String payload, String headersJson, int attempts) {

    /** Events with the same order key are sent one after another. */
    OrderKey orderKey() {
        return new OrderKey(topic, key);
    }

    record OrderKey(String topic, String key) {
    }
}
