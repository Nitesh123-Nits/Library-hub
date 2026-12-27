package io.libraryhub.outbox;

import java.util.Map;
import java.util.Objects;

/**
 * An event to publish.
 *
 * @param key     what must stay in order, such as the loan ID; also the Kafka key
 * @param type    what happened, such as LOAN_DISBURSED; sent as a header
 * @param payload any object Jackson can serialise. Send IDs and amounts, not personal data
 * @param headers extra Kafka headers
 */
public record OutboxMessage(String topic, String key, String type, Object payload, Map<String, String> headers) {

    public OutboxMessage {
        if (topic == null || !topic.matches("[A-Za-z0-9._-]{1,249}")) {
            throw new IllegalArgumentException("Not a valid Kafka topic: " + topic);
        }
        requireText("key", key, 128);
        requireText("type", type, 100);
        Objects.requireNonNull(payload, "payload");
        headers = Map.copyOf(headers);
    }

    public OutboxMessage(String topic, String key, String type, Object payload) {
        this(topic, key, type, payload, Map.of());
    }

    private static void requireText(String name, String value, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(name + " must have 1 to " + maxLength + " characters");
        }
    }
}
