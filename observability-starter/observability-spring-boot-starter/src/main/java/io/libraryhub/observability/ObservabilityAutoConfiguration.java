package io.libraryhub.observability;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryTracingAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.tracing.SpanExporters;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

@AutoConfiguration(before = OpenTelemetryTracingAutoConfiguration.class)
@ConditionalOnProperty(name = "observability.enabled", matchIfMissing = true)
@EnableConfigurationProperties(ObservabilityProperties.class)
public class ObservabilityAutoConfiguration {

    @Bean
    DataCleaner observabilityDataCleaner(ObjectProvider<TraceValueMasker> maskers) {
        return new DataCleaner(maskers.orderedStream().toList());
    }

    /** Spring Boot sends traces to these. Each one only gets to see cleaned traces. */
    @Bean
    @ConditionalOnMissingBean
    SpanExporters cleaningSpanExporters(ObjectProvider<SpanExporter> exporters, DataCleaner cleaner) {
        return SpanExporters.of(exporters.orderedStream().map(exporter -> new CleaningSpanExporter(exporter, cleaner)).toList());
    }

    /** Also keeps Prometheus small: every different label value is stored as a series of its own. */
    @Bean
    static MeterFilter cleanPathsInMetrics(ObjectProvider<DataCleaner> cleaner) {
        return new MeterFilter() {
            @Override
            public Meter.Id map(Meter.Id id) {
                String path = id.getName().startsWith("http.client.requests") ? id.getTag(DataCleaner.PATH) : null;
                return path == null ? id : id.replaceTags(Tags.of(id.getTagsAsIterable()).and(DataCleaner.PATH, cleaner.getObject().cleanPath(path)));
            }
        };
    }

    @Bean
    static BeanPostProcessor tracedExecutors() {
        return new TracedExecutors();
    }

    @Bean
    StartupReport observabilityStartupReport(ApplicationContext context, ObservabilityProperties settings) {
        return new StartupReport(context, settings);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = PiiShieldMasker.PII_MASKER)
    static class PiiShield {

        @Bean
        TraceValueMasker piiShieldTraceValueMasker(BeanFactory beans) {
            return PiiShieldMasker.from(beans);
        }
    }

    // ---- clients created with "new" or RestClient.create() instead of Spring Boot's builders

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RestTemplate.class)
    static class RestTemplates {

        @Bean
        static BeanPostProcessor tracedRestTemplates(ObjectProvider<ObservationRegistry> registry) {
            return new ClientPostProcessor<>(RestTemplate.class, registry, (client, observations) -> {
                client.setObservationRegistry(observations);
                return client;
            });
        }

        @Bean
        static BeanPostProcessor tracedRestClients(ObjectProvider<ObservationRegistry> registry) {
            return new ClientPostProcessor<>(RestClient.class, registry,
                    (client, observations) -> client.mutate().observationRegistry(observations).build());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(WebClient.class)
    static class WebClients {

        @Bean
        static BeanPostProcessor tracedWebClients(ObjectProvider<ObservationRegistry> registry) {
            return new ClientPostProcessor<>(WebClient.class, registry,
                    (client, observations) -> client.mutate().observationRegistry(observations).build());
        }
    }
}
