package io.libraryhub.guardtest;

import feign.Feign;
import feign.RequestInterceptor;
import feign.RequestLine;
import io.libraryhub.guardtest.GuardTestApplication.Inner;
import io.libraryhub.guardtest.GuardTestApplication.Outer;
import io.libraryhub.transactionguard.RemoteCallInTransactionError;
import io.libraryhub.transactionguard.TransactionGuard;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, classes = {GuardTestApplication.class, OtherClientsTest.Clients.class})
class OtherClientsTest {

    interface Partner {
        @RequestLine("GET /")
        void call();
    }

    @Autowired
    Outer outer;
    @Autowired
    Inner inner;
    @Autowired
    TransactionGuard guard;
    @Autowired
    WebClient.Builder webClient;
    @Autowired
    RequestInterceptor feignInterceptor;
    @Autowired
    KafkaTemplate<String, String> kafka;

    @AfterEach
    void forgetViolationsMadeOnPurpose() {
        guard.clear();
    }

    @Test
    void webClient() {
        assertGuarded("HTTP GET", () -> webClient.build().get().uri(inner.url()).retrieve().toBodilessEntity().block());
    }

    @Test
    void feign() {
        Partner partner = Feign.builder().requestInterceptor(feignInterceptor)
                .target(Partner.class, inner.url().replaceAll("/customers.*", ""));
        assertGuarded("HTTP GET", partner::call);
    }

    /** A real producer without a broker: the guard must act before Kafka tries, and fails, to connect. */
    @Test
    void kafkaInsideATransactionButNotAfterItsCommit() {
        assertGuarded("Kafka send to loans", this::sendWithoutBroker);

        guard.clear();
        outer.inTransaction(() -> TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sendWithoutBroker();
            }
        }));
        assertThat(guard.violations()).isEmpty();
    }

    private void sendWithoutBroker() {
        try {
            kafka.send("loans", "disbursed");
        } catch (KafkaException noBroker) {
            // expected: nothing listens on that port
        }
    }

    private void assertGuarded(String call, Runnable work) {
        work.run();
        assertThat(guard.violations()).isEmpty();
        assertThatThrownBy(() -> outer.inTransaction(work)).hasStackTraceContaining(RemoteCallInTransactionError.class.getName());
        assertThat(guard.violations().get(0).call()).startsWith(call);
    }

    @Configuration(proxyBeanMethods = false)
    static class Clients {

        @Bean
        DefaultKafkaProducerFactory<String, String> producers() {
            return new DefaultKafkaProducerFactory<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1",
                    ProducerConfig.MAX_BLOCK_MS_CONFIG, 50), new StringSerializer(), new StringSerializer());
        }

        @Bean
        KafkaTemplate<String, String> kafkaTemplate(DefaultKafkaProducerFactory<String, String> producers) {
            return new KafkaTemplate<>(producers);
        }
    }
}
