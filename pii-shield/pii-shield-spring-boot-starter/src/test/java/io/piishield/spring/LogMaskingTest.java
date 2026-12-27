package io.piishield.spring;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class LogMaskingTest {

    private static final Logger log = LoggerFactory.getLogger(LogMaskingTest.class);
    private static final String[] SECRETS = {"ABCPE1234F", "9876543210", "12345678901", "482913", "hunter2"};

    private ConfigurableApplicationContext context;

    @AfterEach
    void close() {
        MDC.clear();
        if (context != null) {
            context.close();
        }
        // The next application must set up logging from scratch
        LoggingSystem.get(getClass().getClassLoader()).cleanUp();
    }

    @Test
    void masksMessageArgumentsAndNestedStackTraces(CapturedOutput output) {
        start();
        logEverything();

        assertThat(output.getAll()).contains("MARK", "XXXXXX234F", "XXXXXX3210", "XXXXXXX8901", "Caused by")
                .doesNotContain(SECRETS);
    }

    @Test
    void structuredLogsAreMaskedAndStayValidJson(CapturedOutput output) throws Exception {
        start("--logging.structured.format.console=ecs");
        MDC.put("mobile", "9876543210");
        logEverything();

        assertThat(output.getAll()).doesNotContain(SECRETS);
        String line = output.getAll().lines().filter(l -> l.startsWith("{") && l.contains("MARK")).findFirst().orElseThrow();
        JsonNode json = new ObjectMapper().readTree(line);
        assertThat(json.get("mobile").asText()).isEqualTo("XXXXXX3210");
        assertThat(json.get("message").asText()).contains("accountNumber=XXXXXXX8901");
    }

    @Test
    void canBeSwitchedOff(CapturedOutput output) {
        start("--pii-shield.logging.enabled=false");
        log.info("MARK ABCPE1234F");

        assertThat(output.getAll()).contains("ABCPE1234F");
    }

    @Test
    void propertiesConfigureLogMasking(CapturedOutput output) {
        start("--pii-shield.keys.account-number=loanRef,beneAcc",
                "--pii-shield.custom-patterns[0].type=SECRET",
                "--pii-shield.custom-patterns[0].regex=CUST-[0-9]{6}");
        log.info("MARK loanRef=12345678901 CUST-123456");

        assertThat(output.getAll()).contains("MARK loanRef=XXXXXXX8901 [REDACTED]");
    }

    @Test
    void uncoveredAppenderIsReportedOrStopsStartup(CapturedOutput output) {
        start();
        LoggerContext logback = (LoggerContext) LoggerFactory.getILoggerFactory();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.setName("REMOTE");
        appender.setContext(logback);
        appender.start();
        logback.getLogger("remote").addAppender(appender);

        SpringApplication second = application();
        assertThatThrownBy(() -> second.run("--pii-shield.logging.fail-on-uncovered-appender=true"))
                .hasMessageContaining("REMOTE");
        application().run().close();
        assertThat(output.getAll()).contains("NOT masking some log output", "REMOTE");
    }

    private void start(String... args) {
        context = application().run(args);
    }

    private static SpringApplication application() {
        SpringApplication application = new SpringApplication(TestApp.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        return application;
    }

    private static void logEverything() {
        Exception cause = new IllegalStateException("bureau rejected pan=ABCPE1234F");
        log.error("MARK pan {} accountNumber={} body {}", "ABCPE1234F", "12345678901",
                "{\"mobile\":9876543210,\"otp\":\"482913\",\"password\":\"hunter2\"}", new RuntimeException("mobile 9876543210", cause));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class TestApp {
    }
}
