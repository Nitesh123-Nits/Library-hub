package io.libraryhub.observability;

import io.micrometer.observation.ObservationPredicate;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.autoconfigure.endpoint.web.WebEndpointProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.DispatcherServlet;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(DispatcherServlet.class)
@ConditionalOnProperty(name = "observability.enabled", matchIfMissing = true)
public class HttpObservabilityAutoConfiguration {

    /** Right after Spring Boot's filter that starts the trace, and before security, so that a 401 has an ID as well. */
    @Bean
    FilterRegistrationBean<TraceIdHeaderFilter> traceIdHeaderFilter(ObjectProvider<Tracer> tracer) {
        FilterRegistrationBean<TraceIdHeaderFilter> filter = new FilterRegistrationBean<>(new TraceIdHeaderFilter(tracer));
        filter.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        filter.setDispatcherTypes(DispatcherType.REQUEST);
        return filter;
    }

    /** Health checks and metric scrapes would be most of the traces. */
    @Bean
    ObservationPredicate ignoreActuatorRequests(ObjectProvider<WebEndpointProperties> endpoints) {
        WebEndpointProperties properties = endpoints.getIfAvailable();
        String basePath = properties == null ? "" : properties.getBasePath();
        return (name, context) -> !StringUtils.hasText(basePath)
                || !(context instanceof ServerRequestObservationContext request)
                || !isBelow(request.getCarrier(), basePath);
    }

    private static boolean isBelow(HttpServletRequest request, String basePath) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals(basePath) || path.startsWith(basePath + "/");
    }
}
