package io.libraryhub.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Uses its own producer: the application's may serialise differently, or give weaker guarantees. */
class KafkaOutboxSender implements OutboxSender, DisposableBean {

    private static final TypeReference<Map<String, String>> HEADERS = new TypeReference<>() {
    };

    private final DefaultKafkaProducerFactory<String, String> producerFactory;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;

    /** @param applicationConfig connection, security and tuning settings to start from */
    KafkaOutboxSender(Map<String, Object> applicationConfig, Duration sendTimeout, ObjectMapper mapper) {
        Map<String, Object> config = new HashMap<>(applicationConfig);
        config.remove(ProducerConfig.TRANSACTIONAL_ID_CONFIG);
        config.remove(ProducerConfig.RETRIES_CONFIG); // Kafka's default: retry until the delivery timeout
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        // Stored by all in-sync replicas, without duplicates or reordering inside the producer
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 5);
        // Kafka gives up before the relay does, so an event reported as failed cannot still arrive later
        int timeout = Math.toIntExact(sendTimeout.toMillis());
        config.put(ProducerConfig.LINGER_MS_CONFIG, 0);
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, timeout);
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, timeout);
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, timeout / 2);
        this.producerFactory = new DefaultKafkaProducerFactory<>(config);
        this.kafka = new KafkaTemplate<>(producerFactory);
        this.mapper = mapper;
    }

    @Override
    public CompletableFuture<?> send(PendingEvent event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(event.topic(), event.key(), event.payload());
        headers(event).forEach((name, value) -> record.headers().add(name, value.getBytes(StandardCharsets.UTF_8)));
        record.headers().add(OutboxHeaders.EVENT_ID, event.eventId().getBytes(StandardCharsets.UTF_8));
        record.headers().add(OutboxHeaders.EVENT_TYPE, event.type().getBytes(StandardCharsets.UTF_8));
        return kafka.send(record);
    }

    private Map<String, String> headers(PendingEvent event) {
        if (event.headersJson() == null) {
            return Map.of();
        }
        try {
            return mapper.readValue(event.headersJson(), HEADERS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored headers are not readable", e);
        }
    }

    @Override
    public void destroy() {
        producerFactory.destroy();
    }
}
