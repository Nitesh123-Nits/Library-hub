package io.libraryhub.observability;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.ClassUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Translates the few settings of this library into Spring Boot's own. They are added with the lowest priority, so whatever
 * a service sets itself wins.
 */
class ObservabilityDefaults implements EnvironmentPostProcessor {

    private static final String RESPONSE_TIME_BUCKETS = "50ms,100ms,200ms,500ms,1s,2s,5s,10s";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        ObservabilityProperties settings = Binder.get(environment).bindOrCreate("observability", ObservabilityProperties.class);
        Map<String, Object> defaults = settings.enabled() ? defaults(settings, environment) : tracingOff();
        environment.getPropertySources().addLast(new MapPropertySource("observabilityDefaults", defaults));
    }

    private static Map<String, Object> defaults(ObservabilityProperties settings, ConfigurableEnvironment environment) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        if (agentIsAttached()) { // it traces already, and both would trace every request twice
            defaults.putAll(tracingOff());
        }
        if (settings.collector() != null) {
            defaults.put("management.otlp.tracing.endpoint", settings.collector() + "/v1/traces");
        }
        defaults.put("management.tracing.sampling.probability", settings.sampling());

        defaults.put("management.endpoints.web.exposure.include", "health,prometheus");
        defaults.put("management.metrics.distribution.slo.http.server.requests", RESPONSE_TIME_BUCKETS);
        defaults.put("management.metrics.distribution.slo.http.client.requests", RESPONSE_TIME_BUCKETS);
        if (environment.containsProperty("spring.application.name")) {
            defaults.put("management.metrics.tags.application", "${spring.application.name}");
        }

        // Off in Spring Boot unless asked for
        defaults.put("spring.kafka.template.observation-enabled", true);
        defaults.put("spring.kafka.listener.observation-enabled", true);
        defaults.put("spring.rabbitmq.template.observation-enabled", true);
        defaults.put("spring.rabbitmq.listener.simple.observation-enabled", true);
        defaults.put("spring.rabbitmq.listener.direct.observation-enabled", true);
        defaults.put("spring.reactor.context-propagation", "auto");

        defaults.putIfAbsent("jdbc.datasource-proxy.enabled", settings.database());
        defaults.put("jdbc.includes", "QUERY"); // not every connection and every fetched row
        if (settings.jsonLogs()) {
            defaults.put("logging.structured.format.console", "ecs");
        }
        return defaults;
    }

    private static Map<String, Object> tracingOff() {
        Map<String, Object> off = new LinkedHashMap<>();
        off.put("management.tracing.enabled", false);
        off.put("jdbc.datasource-proxy.enabled", false);
        return off;
    }

    static boolean agentIsAttached() {
        return ClassUtils.isPresent("io.opentelemetry.javaagent.OpenTelemetryAgent", ClassLoader.getSystemClassLoader());
    }
}
