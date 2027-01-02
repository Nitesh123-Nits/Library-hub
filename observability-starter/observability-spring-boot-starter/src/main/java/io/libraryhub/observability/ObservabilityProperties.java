package io.libraryhub.observability;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;

/**
 * @param enabled   false turns tracing and the metrics endpoint off
 * @param collector address of an OpenTelemetry collector that accepts OTLP over HTTP, such as http://otel-collector:4318.
 *                  Without it, log lines still carry a trace ID, but no traces are sent
 * @param sampling  share of requests whose trace is sent, from 0.0 to 1.0. Trace IDs in logs do not depend on it
 * @param database  whether database queries appear in traces
 * @param jsonLogs  whether the console log is written as JSON
 */
@ConfigurationProperties("observability")
public record ObservabilityProperties(
        @DefaultValue("true") boolean enabled,
        String collector,
        @DefaultValue("0.1") double sampling,
        @DefaultValue("true") boolean database,
        @DefaultValue("false") boolean jsonLogs) {

    public ObservabilityProperties {
        if (!(sampling >= 0 && sampling <= 1)) {
            throw new IllegalArgumentException("observability.sampling must be between 0.0 and 1.0, but is " + sampling);
        }
        collector = collector == null || collector.isBlank() ? null : checked(collector.strip());
    }

    private static String checked(String address) {
        boolean usable;
        try {
            URI uri = URI.create(address);
            usable = uri.getHost() != null && ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            usable = false;
        }
        if (!usable) {
            throw new IllegalArgumentException("observability.collector must be an address like http://otel-collector:4318, but is '" + address + "'");
        }
        return address.replaceFirst("/+$", "").replaceFirst("/v1/traces$", "");
    }
}
