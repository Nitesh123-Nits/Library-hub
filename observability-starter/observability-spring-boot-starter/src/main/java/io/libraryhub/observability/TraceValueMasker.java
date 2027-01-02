package io.libraryhub.observability;

/**
 * Masks customer data in text that is about to leave the service inside a trace or a metric: addresses, SQL text, error messages.
 * Declare a bean of this type to add your own rules. With PII Shield in the service, its rules are used already.
 */
@FunctionalInterface
public interface TraceValueMasker {

    String mask(String value);
}
