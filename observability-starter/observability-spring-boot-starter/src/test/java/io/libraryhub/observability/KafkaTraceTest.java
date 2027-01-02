package io.libraryhub.observability;

import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** With Kafka beans that the service declares itself, which Spring Boot's own properties do not reach. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.application.name=orders", "spring.datasource.url=jdbc:h2:mem:kafka",
        "spring.kafka.consumer.group-id=test", "spring.kafka.consumer.auto-offset-reset=earliest"})
@AutoConfigureObservability
@Testcontainers(disabledWithoutDocker = true)
@DirtiesContext // closes the application before its broker goes away
class KafkaTraceTest {

    @Container
    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.1");

    static final BlockingQueue<String> traceIdsOfListener = new LinkedBlockingQueue<>();

    @Autowired
    KafkaTemplate<String, String> template;
    @Autowired
    ObservationRegistry observations;
    @Autowired
    Tracer tracer;

    @Test
    void theListenerContinuesTheTrace() throws InterruptedException {
        String sent = Observation.createNotStarted("order", observations).observe(() -> {
            template.send("orders", "paid");
            return tracer.currentSpan().context().traceId();
        });
        assertThat(traceIdsOfListener.poll(30, TimeUnit.SECONDS)).isEqualTo(sent);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class App {

        @Bean
        InMemorySpanExporter exporter() {
            return InMemorySpanExporter.create();
        }

        @Bean
        KafkaTemplate<String, String> ownTemplate(ProducerFactory<String, String> factory) {
            return new KafkaTemplate<>(factory);
        }

        @Bean
        ConcurrentKafkaListenerContainerFactory<String, String> ownFactory(ConsumerFactory<String, String> consumers) {
            ConcurrentKafkaListenerContainerFactory<String, String> factory = new ConcurrentKafkaListenerContainerFactory<>();
            factory.setConsumerFactory(consumers);
            return factory;
        }

        @Bean
        Listener listener() {
            return new Listener();
        }
    }

    static class Listener {

        @KafkaListener(topics = "orders", containerFactory = "ownFactory")
        void listen(String message) {
            traceIdsOfListener.add(String.valueOf(MDC.get("traceId")));
        }
    }
}
