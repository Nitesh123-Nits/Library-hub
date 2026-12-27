package io.piishield.core;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a response DTO field to be masked when a Spring MVC controller writes it as JSON.
 * Other uses of Jackson (HTTP clients, Kafka, Redis) still see the real value.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface Sensitive {

    PiiType value();
}
