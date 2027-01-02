package io.libraryhub.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import feign.Feign;
import feign.RequestInterceptor;
import feign.RequestLine;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.piishield.core.PiiMasker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** A request that goes through everything that usually loses the trace. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.application.name=order-service", "observability.sampling=1.0", "spring.datasource.url=jdbc:h2:mem:trace"})
@AutoConfigureObservability
class TraceTest {

    private static final String PAN = "ABCPE1234F";

    /** A caller from outside. The injected one would start traces of its own. */
    private TestRestTemplate http;
    @LocalServerPort
    int port;
    @Autowired
    InMemorySpanExporter exported;
    @Autowired
    SdkTracerProvider tracing;

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final ch.qos.logback.classic.Logger root = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @BeforeEach
    void listen() {
        http = new TestRestTemplate(new RestTemplateBuilder().rootUri("http://localhost:" + port));
        logs.start();
        root.addAppender(logs);
        spans();
        exported.reset();
    }

    @AfterEach
    void stopListening() {
        root.detachAppender(logs);
    }

    @Test
    void oneTraceIdFollowsTheRequestEverywhere() {
        ResponseEntity<String> response = http.getForEntity("/order", String.class);

        String traceId = response.getHeaders().getFirst("X-Trace-Id");
        assertThat(response.getBody()).isEqualTo("paid paid paid");
        assertThat(traceId).hasSize(32);
        assertThat(logs.list).filteredOn(line -> line.getLoggerName().equals("demo"))
                .hasSize(5) // order, @Async, and the payment that each of the three clients asked for
                .allSatisfy(line -> assertThat(line.getMDCPropertyMap()).containsEntry("traceId", traceId));
        assertThat(spans()).allSatisfy(span -> assertThat(span.getTraceId()).isEqualTo(traceId));
        assertThat(spans()).extracting(SpanData::getName).contains("http get /order", "http get", "http get /payment", "query");
    }

    @Test
    void customerDataInAddressesAndSqlParametersIsNotSent() {
        http.getForEntity("/kyc-by-link", String.class);

        assertThat(spans()).extracting(SpanData::getName).contains("http get", "query");
        assertThat(spans().toString()).contains("/payment").doesNotContain("pan=", PAN);
        assertThat(spans().toString()).contains("select ?");
        assertThat(http.getForObject("/actuator/prometheus", String.class)).contains("http_client_requests_seconds_count", "uri=\"/payment\"")
                .doesNotContain("pan=", PAN);
    }

    @Test
    void piiShieldMasksWhatIsLeft() {
        http.getForEntity("/kyc/" + PAN, String.class);

        assertThat(spans()).extracting(SpanData::getName).contains("http get /kyc/{pan}", "query");
        assertThat(spans().toString()).contains("/kyc/******", "KYC failed for ******", "select '******'").doesNotContain(PAN);
    }

    @Test
    void metricsAreAvailableAndHealthChecksAreNotTraced() {
        http.getForEntity("/order", String.class);
        spans();
        exported.reset();

        String metrics = http.getForObject("/actuator/prometheus", String.class);
        http.getForEntity("/actuator/health", String.class);

        assertThat(metrics).contains("http_server_requests_seconds_bucket{application=\"order-service\"", "le=\"0.5\"",
                "uri=\"/order\"", "hikaricp_connections_active");
        assertThat(metrics.lines().filter(line -> line.startsWith("http_server"))).noneMatch(line -> line.contains("/actuator"));
        assertThat(spans()).isEmpty();
        assertThat(http.getForEntity("/actuator/env", String.class).getStatusCode().value()).isEqualTo(404);
    }

    private List<SpanData> spans() {
        tracing.forceFlush().join(5, TimeUnit.SECONDS);
        return exported.getFinishedSpanItems();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EnableAsync
    @Import({Endpoints.class, Background.class})
    static class App {

        @Bean
        InMemorySpanExporter exporter() {
            return InMemorySpanExporter.create();
        }

        @Bean
        PiiMasker piiMasker() {
            return new PiiMasker();
        }

        @Bean
        RestTemplate restTemplate() { // the mistake that is in most services
            return new RestTemplate();
        }

        @Bean
        RestClient restClient() {
            return RestClient.create();
        }

        @Bean
        ThreadPoolTaskExecutor notifications() { // has its own decorator, which must keep working
            ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
            executor.setTaskDecorator(task -> () -> {
                Background.decorated.set(true);
                task.run();
            });
            return executor;
        }
    }

    @Component
    static class Background {

        static final ThreadLocal<Boolean> decorated = new ThreadLocal<>();

        @Async("notifications")
        CompletableFuture<Boolean> send() {
            LoggerFactory.getLogger("demo").info("notification sent");
            return CompletableFuture.completedFuture(decorated.get());
        }
    }

    interface PaymentClient {

        @RequestLine("GET /payment")
        String pay();
    }

    @RestController
    static class Endpoints {

        private static final Logger log = LoggerFactory.getLogger("demo");

        @Autowired
        RestTemplate restTemplate;
        @Autowired
        RestClient restClient;
        @Autowired
        RequestInterceptor feignInterceptor;
        @Autowired
        Background background;
        @Autowired
        JdbcTemplate jdbc;
        @Autowired
        Environment environment;

        @GetMapping("/order")
        String order() {
            log.info("order received");
            if (!Boolean.TRUE.equals(background.send().join())) {
                throw new IllegalStateException("The service's own decorator was lost");
            }
            PaymentClient feign = Feign.builder().requestInterceptor(feignInterceptor).target(PaymentClient.class, url(""));
            return restTemplate.getForObject(url("/payment"), String.class) + " "
                    + restClient.get().uri(url("/payment")).retrieve().body(String.class) + " " + feign.pay();
        }

        @GetMapping("/payment")
        String payment(@RequestParam(required = false) String pan) {
            log.info("payment done");
            jdbc.queryForObject("select ?", String.class, pan == null ? "1" : pan);
            return "paid";
        }

        @GetMapping("/kyc-by-link")
        String kycByLink() {
            return restTemplate.getForObject(url("/payment?pan=" + PAN), String.class);
        }

        @GetMapping("/kyc/{pan}")
        String kyc(@PathVariable String pan) {
            jdbc.queryForObject("select '" + pan + "'", String.class);
            throw new IllegalStateException("KYC failed for " + pan);
        }

        private String url(String path) {
            return "http://localhost:" + environment.getProperty("local.server.port") + path;
        }
    }
}
