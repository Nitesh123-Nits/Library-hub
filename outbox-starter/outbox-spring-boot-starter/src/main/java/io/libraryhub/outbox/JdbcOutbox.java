package io.libraryhub.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;

class JdbcOutbox implements Outbox {

    private final DataSource dataSource;
    private final OutboxStore store;
    private final ObjectMapper mapper;
    private final int maxPayloadBytes;
    private final Clock clock;

    JdbcOutbox(DataSource dataSource, OutboxStore store, ObjectMapper mapper, int maxPayloadBytes, Clock clock) {
        this.dataSource = dataSource;
        this.store = store;
        this.mapper = mapper;
        this.maxPayloadBytes = maxPayloadBytes;
        this.clock = clock;
    }

    @Override
    public String publish(OutboxMessage message) {
        // This DataSource's own transaction: one on another database would not roll the event back
        if (!TransactionSynchronizationManager.isActualTransactionActive() || !TransactionSynchronizationManager.hasResource(dataSource)) {
            throw new IllegalStateException("Outbox.publish needs an active transaction on the outbox DataSource: add @Transactional");
        }
        String payload = json(message.payload());
        int size = payload.getBytes(StandardCharsets.UTF_8).length;
        if (size > maxPayloadBytes) { // Kafka would refuse it for ever, and block every later event with this key
            throw new IllegalArgumentException("Event " + message.type() + " has " + size + " bytes; outbox.max-payload-bytes is " + maxPayloadBytes);
        }
        String eventId = UUID.randomUUID().toString();
        store.insert(eventId, message, payload, message.headers().isEmpty() ? null : json(message.headers()), clock.millis());
        return eventId;
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Could not serialise the event", e);
        }
    }
}
