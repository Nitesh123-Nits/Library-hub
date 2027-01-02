package io.libraryhub.observability;

import feign.RequestInterceptor;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/** Keeps the trace going through Feign clients. With feign-micrometer in the service, Spring Cloud does this, and times calls too. */
@AutoConfiguration
@ConditionalOnClass(RequestInterceptor.class)
@ConditionalOnMissingClass("feign.micrometer.MicrometerObservationCapability")
@ConditionalOnProperty(name = "observability.enabled", matchIfMissing = true)
public class FeignObservabilityAutoConfiguration {

    @Bean
    RequestInterceptor traceFeignInterceptor(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        return request -> {
            Tracer current = tracer.getIfAvailable();
            Span span = current == null ? null : current.currentSpan();
            if (span != null) {
                propagator.ifAvailable(headers -> headers.inject(span.context(), request, (template, name, value) -> {
                    template.removeHeader(name); // a retry runs this again on the same request
                    template.header(name, value);
                }));
            }
        };
    }
}
