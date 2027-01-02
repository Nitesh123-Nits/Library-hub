package io.libraryhub.observability;

import io.micrometer.context.ContextExecutorService;
import io.micrometer.context.ContextSnapshotFactory;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.Kind;
import io.micrometer.observation.transport.ReceiverContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** The code in GUIDE.md. Change both together. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.application.name=guide", "observability.sampling=1.0", "spring.datasource.url=jdbc:h2:mem:guide",
        "spring.kafka.consumer.group-id=guide", "spring.kafka.consumer.auto-offset-reset=earliest"})
@AutoConfigureObservability
@Testcontainers(disabledWithoutDocker = true)
@DirtiesContext
class GuideTest {

    @Container
    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.1");

    @Autowired
    ObservationRegistry observations;
    @Autowired
    TraceHeaders traceHeaders;
    @Autowired
    ThreadPoolTaskExecutor paymentExecutor;
    @Autowired
    ExecutorService wrappedPool;
    @Autowired
    ProducerFactory<String, String> producers;
    @Autowired
    LoanEventListener listener;
    @Autowired
    TestRestTemplate http;
    @Autowired
    InMemorySpanExporter exported;
    @Autowired
    SdkTracerProvider tracing;

    @Test
    void completableFutureKeepsTheIdOnlyWithAnExecutor() {
        inTrace("parallel", () -> {
            String traceId = MDC.get("traceId");
            assertThat(CompletableFuture.supplyAsync(() -> String.valueOf(MDC.get("traceId"))).join()).isEqualTo("null"); // the limit
            assertThat(CompletableFuture.supplyAsync(() -> MDC.get("traceId"), paymentExecutor).join()).isEqualTo(traceId);
            assertThat(CompletableFuture.supplyAsync(() -> MDC.get("traceId"), wrappedPool).join()).isEqualTo(traceId);
        });
    }

    /** The sender has no trace of its own, like the relay of the outbox library: only the stored headers link the two. */
    @Test
    void everyRecordOfABatchContinuesItsOwnTrace() throws InterruptedException {
        KafkaTemplate<String, String> relay = new KafkaTemplate<>(producers);
        Map<String, String> sent = new HashMap<>();
        for (String loan : List.of("L-1", "L-2")) {
            Map<String, String> stored = new HashMap<>();
            inTrace("disburse", () -> {
                stored.putAll(traceHeaders.current());
                sent.put(loan, MDC.get("traceId"));
            });
            ProducerRecord<String, String> record = new ProducerRecord<>("loans", 0, loan, loan);
            stored.forEach((name, value) -> record.headers().add(name, value.getBytes(StandardCharsets.UTF_8)));
            relay.send(record);
        }
        relay.send("loans", 0, "L-3", "L-3"); // without headers
        relay.flush();

        Map<String, String> received = new HashMap<>();
        for (int i = 0; i < 6; i++) { // each record is seen twice: in the listener and in its @Async method
            String[] seen = listener.seen.poll(30, TimeUnit.SECONDS);
            assertThat(seen).isNotNull();
            assertThat(received.putIfAbsent(seen[0], seen[1])).isIn(null, seen[1]);
        }
        assertThat(received).containsAllEntriesOf(sent);
        assertThat(received.get("L-3")).hasSize(32).isNotIn(sent.values());
        assertThat(traceHeaders.current()).isEmpty();
    }

    @Test
    void errorsCarryTheIdAndOwnStepsAppearInTheTrace() {
        ResponseEntity<ProblemDetail> response = http.getForEntity("/eligibility", ProblemDetail.class);
        assertThat(response.getBody().getProperties()).containsEntry("traceId", response.getHeaders().getFirst("X-Trace-Id"));

        tracing.forceFlush().join(5, TimeUnit.SECONDS);
        assertThat(exported.getFinishedSpanItems()).anySatisfy(span -> {
            assertThat(span.getName()).isEqualTo("loan.eligibility");
            assertThat(span.getAttributes().toString()).contains("product=\"gold-loan\"", "loan.id=\"L-9\"");
        });
    }

    private void inTrace(String name, Runnable work) {
        Observation.createNotStarted(name, observations).observe(work);
    }

    // ---------------- from here on: as in GUIDE.md

    @Component
    static class TraceHeaders {

        private final Tracer tracer;
        private final Propagator propagator;
        private final ObservationRegistry observations;

        TraceHeaders(Tracer tracer, Propagator propagator, ObservationRegistry observations) {
            this.tracer = tracer;
            this.propagator = propagator;
            this.observations = observations;
        }

        /** The current trace as headers, to store or send with an event. */
        Map<String, String> current() {
            Map<String, String> headers = new HashMap<>();
            Span span = tracer.currentSpan();
            if (span != null) {
                propagator.inject(span.context(), headers, Map::put);
            }
            return headers;
        }

        /** Runs the work in the trace that the record came from, or in a new one if it carries none. */
        void continueFrom(ConsumerRecord<?, ?> record, Runnable work) {
            ReceiverContext<ConsumerRecord<?, ?>> context = new ReceiverContext<>((carrier, name) -> {
                Header header = carrier.headers().lastHeader(name);
                return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
            }, Kind.CONSUMER);
            context.setCarrier(record);
            Observation.createNotStarted("kafka.batch.record", () -> context, observations)
                    .lowCardinalityKeyValue("topic", record.topic())
                    .observe(work);
        }
    }

    static class LoanEventListener {

        final BlockingQueue<String[]> seen = new LinkedBlockingQueue<>();

        private final TraceHeaders trace;
        private final Background background;

        LoanEventListener(TraceHeaders trace, Background background) {
            this.trace = trace;
            this.background = background;
        }

        @KafkaListener(topics = "loans", batch = "true")
        void onLoanEvents(List<ConsumerRecord<String, String>> records) {
            for (ConsumerRecord<String, String> record : records) {
                trace.continueFrom(record, () -> handle(record));
            }
        }

        private void handle(ConsumerRecord<String, String> record) {
            seen.add(new String[]{record.key(), MDC.get("traceId")});
            background.notify(record.key(), seen);
        }
    }

    static class Background {

        @Async("paymentExecutor")
        void notify(String loan, BlockingQueue<String[]> seen) {
            seen.add(new String[]{loan, MDC.get("traceId")});
        }
    }

    @RestControllerAdvice
    static class ApiErrors {

        @ExceptionHandler(IllegalStateException.class)
        ProblemDetail handle(IllegalStateException e) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, "The loan could not be checked");
            problem.setProperty("traceId", MDC.get("traceId"));
            return problem;
        }
    }

    @RestController
    static class EligibilityController {

        private final ObservationRegistry observations;

        EligibilityController(ObservationRegistry observations) {
            this.observations = observations;
        }

        @GetMapping("/eligibility")
        void check() {
            Observation.createNotStarted("loan.eligibility", observations)
                    .lowCardinalityKeyValue("product", "gold-loan") // few possible values: also a label in Prometheus
                    .highCardinalityKeyValue("loan.id", "L-9")      // many possible values: only in the trace
                    .observe(() -> {
                        throw new IllegalStateException("No score");
                    });
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EnableAsync
    @Import({TraceHeaders.class, ApiErrors.class, EligibilityController.class, LoanEventListener.class, Background.class})
    static class App {

        @Bean
        InMemorySpanExporter exporter() {
            return InMemorySpanExporter.create();
        }

        @Bean
        ThreadPoolTaskExecutor paymentExecutor() {
            ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
            executor.setCorePoolSize(8);
            executor.setMaxPoolSize(8);
            executor.setQueueCapacity(100);
            executor.setThreadNamePrefix("payment-");
            return executor;
        }

        @Bean(destroyMethod = "shutdown")
        ExecutorService wrappedPool() {
            return ContextExecutorService.wrap(Executors.newFixedThreadPool(8), ContextSnapshotFactory.builder().build()::captureAll);
        }
    }
}
