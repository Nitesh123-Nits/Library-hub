package io.libraryhub.observability;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.logging.LoggingSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Starts real applications, as the settings are read before Spring's test support would see them. */
@ExtendWith(OutputCaptureExtension.class)
class SetupTest {

    private ConfigurableApplicationContext app;

    /** An application that another test left running would keep its logging setup in place. */
    @BeforeEach
    void resetLogging() {
        LoggingSystem.get(getClass().getClassLoader()).cleanUp();
    }

    @AfterEach
    void stop() {
        if (app != null) {
            app.close();
        }
        // Spring Boot hands logging settings over as system properties, which outlive the application
        Arrays.stream(LoggingSystemProperty.values()).map(LoggingSystemProperty::getEnvironmentVariableName).forEach(System::clearProperty);
    }

    @Test
    void withoutAnySettingLogsCarryTheTraceId(CapturedOutput output) {
        start("spring.application.name=loans");
        String traceId = call().getHeaders().getFirst("X-Trace-Id");

        assertThat(traceId).hasSize(32); // also for the 90% of requests whose trace is not sent
        assertThat(line(output, "hello from the service")).contains(traceId);
        assertThat(output).contains("trace IDs in logs, traces not sent (set observability.collector to send them)")
                .doesNotContain("WARN");
    }

    @Test
    void jsonLogsNameTheServiceAndTheTrace(CapturedOutput output) {
        start("spring.application.name=loans", "observability.json-logs=true");
        String traceId = call().getHeaders().getFirst("X-Trace-Id");

        assertThat(line(output, "hello from the service")).startsWith("{").contains("\"traceId\":\"" + traceId + "\"", "\"name\":\"loans\"");
        assertThat(output).doesNotContain("does not write the trace ID");
    }

    @Test
    void theLogbackFileOfTheGuideWorks(CapturedOutput output) {
        start("spring.application.name=loans", "logging.config=classpath:guide-logback.xml");
        String traceId = call().getHeaders().getFirst("X-Trace-Id");

        assertThat(output.getOut().lines().filter(line -> line.contains("hello from the service")))
                .hasSize(2).anyMatch(line -> line.contains("[" + traceId + "]")).anyMatch(line -> line.contains("\"traceId\":\"" + traceId + "\""));
        assertThat(output).doesNotContain("does not write the trace ID");
    }

    @Test
    void theStartupReportNamesEveryHole(CapturedOutput output) {
        start("logging.pattern.console=%msg%n", "management.endpoints.web.exposure.include=health",
                "observability.collector=http://localhost:4317/", "test.executor=true");
        assertThat(output).contains("traces of 10% of requests sent to http://localhost:4317/v1/traces",
                "set spring.application.name", "log appender 'CONSOLE' does not write the trace ID",
                "/actuator/prometheus is not available", "Use port 4318", "the trace is lost in ExecutorService 'pool'");
    }

    @Test
    void theServicesOwnSettingsWin() {
        start("management.tracing.sampling.probability=0.7", "management.endpoints.web.exposure.include=info", "jdbc.includes=CONNECTION");
        Environment environment = app.getEnvironment();
        assertThat(environment.getProperty("management.tracing.sampling.probability")).isEqualTo("0.7");
        assertThat(environment.getProperty("management.endpoints.web.exposure.include")).isEqualTo("info");
        assertThat(environment.getProperty("jdbc.includes")).isEqualTo("CONNECTION");
    }

    @Test
    void canBeSwitchedOff(CapturedOutput output) {
        start("observability.enabled=false");
        assertThat(call().getHeaders()).doesNotContainKey("X-Trace-Id");
        assertThat(app.getEnvironment().getProperty("management.tracing.enabled")).isEqualTo("false");
        assertThat(output).doesNotContain("Observability:");
    }

    @Test
    void wrongSettingsStopTheStartWithAClearMessage() {
        assertThatThrownBy(() -> start("observability.collector=otel-collector:4318")).rootCause()
                .hasMessageContaining("must be an address like http://otel-collector:4318");
        assertThatThrownBy(() -> start("observability.sampling=10")).rootCause().hasMessageContaining("between 0.0 and 1.0");
    }

    /** The worst collector is not one that is down, but one that accepts connections and then says nothing. */
    @Test
    void aCollectorThatHangsDoesNotSlowRequests() throws IOException {
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            start("observability.sampling=1.0", "observability.collector=http://localhost:" + silent.getLocalPort(),
                    "logging.level.root=warn");
            call(); // warms up
            long start = System.nanoTime();
            for (int i = 0; i < 3_000; i++) { // more than the 2,048 that may wait
                assertThat(call().getStatusCode().value()).isEqualTo(200);
            }
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(20));

            long stop = System.nanoTime();
            app.close(); // tries to send the rest, but gives up
            assertThat(Duration.ofNanos(System.nanoTime() - stop)).as("shutdown").isLessThan(Duration.ofSeconds(15));
        }
    }

    @Test
    void startsInAServiceWithoutKafkaFeignWebFluxOrDatabase() {
        ClassLoader bare = new FilteredClassLoader("org.springframework.kafka", "org.apache.kafka", "feign", "org.springframework.jdbc",
                "org.h2", "com.zaxxer", "org.springframework.web.reactive", "reactor", "io.piishield");
        ClassLoader before = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(bare);
        try {
            app = new SpringApplicationBuilder(App.class).resourceLoader(new DefaultResourceLoader(bare))
                    .run("--server.port=0", "--spring.application.name=bare");
            assertThat(app.containsBean("tracedKafkaBeans")).isFalse();
            assertThat(app.containsBean("tracedWebClients")).isFalse();
            assertThat(call().getHeaders()).containsKey("X-Trace-Id");
        } finally {
            Thread.currentThread().setContextClassLoader(before);
        }
    }

    @Test
    void startsInAServiceWithoutWeb() {
        app = new SpringApplicationBuilder(App.class).web(WebApplicationType.NONE).run();
        assertThat(app.containsBean("traceIdHeaderFilter")).isFalse();
    }

    private void start(String... properties) {
        String[] arguments = Stream.concat(Stream.of("server.port=0", "spring.datasource.url=jdbc:h2:mem:setup"),
                Arrays.stream(properties)).map(property -> "--" + property).toArray(String[]::new);
        app = new SpringApplicationBuilder(App.class).run(arguments);
    }

    private ResponseEntity<String> call() {
        return new RestTemplate().getForEntity("http://localhost:" + app.getEnvironment().getProperty("local.server.port") + "/hello", String.class);
    }

    private static String line(CapturedOutput output, String text) {
        return output.getOut().lines().filter(line -> line.contains(text)).findFirst().orElse("");
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class App {

        @Bean
        Hello hello() {
            return new Hello();
        }

        @Bean
        @ConditionalOnProperty("test.executor")
        ExecutorService pool() {
            return Executors.newFixedThreadPool(1);
        }
    }

    @RestController
    static class Hello {

        @GetMapping("/hello")
        String hello() {
            LoggerFactory.getLogger(Hello.class).info("hello from the service");
            return "hello";
        }
    }
}
