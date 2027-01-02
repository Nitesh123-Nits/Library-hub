package io.libraryhub.observability;

import io.micrometer.context.ContextExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.util.ClassUtils;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** Says at startup what works, and what would leave a hole in a trace. A hole that nobody knows about misleads. */
class StartupReport implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger("io.libraryhub.observability");

    private final ApplicationContext context;
    private final ObservabilityProperties settings;

    StartupReport(ApplicationContext context, ObservabilityProperties settings) {
        this.context = context;
        this.settings = settings;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        if (event.getApplicationContext() != context) {
            return;
        }
        try {
            log.info(summary());
            checks().forEach(check -> log.warn("Observability: {}", check));
        } catch (RuntimeException | LinkageError e) { // a report must not stop a service
            log.warn("Observability: could not check the setup", e);
        }
    }

    String summary() {
        Environment environment = context.getEnvironment();
        if (ObservabilityDefaults.agentIsAttached()) {
            return "Observability: the OpenTelemetry agent is attached, so this library leaves tracing to it";
        }
        if (!environment.getProperty("management.tracing.enabled", Boolean.class, true)) {
            return "Observability: tracing is off (management.tracing.enabled=false)";
        }
        String endpoint = environment.getProperty("management.otlp.tracing.endpoint");
        return "Observability: trace IDs in logs, " + (StringUtils.hasText(endpoint)
                ? "traces of " + percent(environment) + " of requests sent to " + new DataCleaner(List.of()).clean(endpoint)
                : "traces not sent (set observability.collector to send them)");
    }

    private static String percent(Environment environment) {
        double share = environment.getProperty("management.tracing.sampling.probability", Double.class, 0.1);
        return BigDecimal.valueOf(share * 100).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    List<String> checks() {
        List<String> checks = new ArrayList<>();
        Environment environment = context.getEnvironment();
        if (!StringUtils.hasText(environment.getProperty("spring.application.name"))) {
            checks.add("set spring.application.name, or nobody can tell which service a trace or metric belongs to");
        }
        if (environment.getProperty("management.tracing.enabled", Boolean.class, true)
                && ClassUtils.isPresent("ch.qos.logback.classic.LoggerContext", getClass().getClassLoader())) {
            LogbackCheck.appendersWithoutTraceId().forEach(appender -> checks.add("log appender '" + appender
                    + "' does not write the trace ID. Add %X{traceId:-} to its pattern in your Logback file"));
        }
        if (!isExposed(environment)) {
            checks.add("/actuator/prometheus is not available. Add prometheus to management.endpoints.web.exposure.include");
        }
        if (settings.collector() != null && settings.collector().endsWith(":4317")) {
            checks.add("port 4317 usually expects gRPC, but traces are sent over HTTP. Use port 4318");
        }
        for (String name : context.getBeanNamesForType(ExecutorService.class, false, false)) {
            if (!ContextExecutorService.class.isAssignableFrom(context.getBean(name).getClass())) {
                checks.add("the trace is lost in ExecutorService '" + name + "'. Use a ThreadPoolTaskExecutor bean instead, "
                        + "or wrap it: ContextExecutorService.wrap(executor, ContextSnapshotFactory.builder().build()::captureAll)");
            }
        }
        if (ClassUtils.isPresent("org.springframework.kafka.config.AbstractKafkaListenerContainerFactory", getClass().getClassLoader())) {
            checks.addAll(KafkaCheck.batchListeners(context));
        }
        return checks;
    }

    private static boolean isExposed(Environment environment) {
        return list(environment, "include").stream().anyMatch(id -> id.equals("*") || id.equals("prometheus"))
                && list(environment, "exclude").stream().noneMatch(id -> id.equals("*") || id.equals("prometheus"));
    }

    private static List<String> list(Environment environment, String name) {
        return Binder.get(environment)
                .bind("management.endpoints.web.exposure." + name, String[].class).map(Arrays::asList).orElse(List.of());
    }

    private static final class KafkaCheck {

        static List<String> batchListeners(ApplicationContext context) {
            return context.getBeansOfType(AbstractKafkaListenerContainerFactory.class, false, false).entrySet().stream()
                    .filter(factory -> Boolean.TRUE.equals(factory.getValue().isBatchListener()))
                    .map(factory -> "the trace ends at Kafka batch listeners ('" + factory.getKey() + "'): Spring Kafka cannot trace a batch")
                    .toList();
        }
    }
}
