package io.libraryhub.sample.observability.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param paymentUrl where the payment service runs
 * @param kafka      whether a Kafka broker is there
 * @param grafana    address of Grafana for the browser, or empty
 */
@ConfigurationProperties("demo")
public record DemoProperties(String paymentUrl, boolean kafka, String grafana) {
}
