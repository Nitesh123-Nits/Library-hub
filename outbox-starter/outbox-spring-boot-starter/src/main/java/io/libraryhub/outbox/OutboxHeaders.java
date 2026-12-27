package io.libraryhub.outbox;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;

/** Kafka headers set by the relay. */
public final class OutboxHeaders {

    public static final String EVENT_ID = "event-id";
    public static final String EVENT_TYPE = "event-type";

    private OutboxHeaders() {
    }

    public static String eventId(ConsumerRecord<?, ?> record) {
        return required(record, EVENT_ID);
    }

    public static String eventType(ConsumerRecord<?, ?> record) {
        return required(record, EVENT_TYPE);
    }

    private static String required(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        if (header == null) {
            throw new IllegalArgumentException("Record " + record.topic() + "-" + record.partition() + "@" + record.offset()
                    + " has no " + name + " header, so it did not come from an outbox");
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
