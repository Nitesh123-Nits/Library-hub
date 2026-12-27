package io.libraryhub.outbox.sample;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** From a database commit, through a real Kafka, to a database change in the consumer. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers(disabledWithoutDocker = true)
class SampleApplicationTest {

    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    LoanService loans;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    KafkaTemplate<Object, Object> kafka;

    @Test
    void aDisbursalReachesTheLedgerOnceEvenIfKafkaRepeatsIt() {
        String eventId = loans.disburse("L-1", new BigDecimal("50000.00"));
        assertThatThrownBy(() -> loans.disburse("L-1", new BigDecimal("50000.00"))).isInstanceOf(DuplicateKeyException.class);
        waitUntil(() -> entries("L-1") == 1);

        // The relay crashed after sending and sends again, then another loan follows in the same partition
        ProducerRecord<Object, Object> repeat = new ProducerRecord<>(LoanService.TOPIC, 0, "L-1", "{\"loanId\":\"L-1\",\"amount\":50000.00}");
        repeat.headers().add("event-id", eventId.getBytes());
        kafka.send(repeat);
        ProducerRecord<Object, Object> marker = new ProducerRecord<>(LoanService.TOPIC, 0, "L-2", "{\"loanId\":\"L-2\",\"amount\":1}");
        marker.headers().add("event-id", "marker".getBytes());
        kafka.send(marker);
        waitUntil(() -> entries("L-2") == 1);

        assertThat(entries("L-1")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE published_at_ms IS NULL", Integer.class)).isZero();
    }

    private int entries(String loanId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE loan_id = ?", Integer.class, loanId);
    }

    private static void waitUntil(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("timed out").isLessThan(deadline);
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
