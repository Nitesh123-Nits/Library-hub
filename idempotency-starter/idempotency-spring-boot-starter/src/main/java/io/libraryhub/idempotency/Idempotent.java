package io.libraryhub.idempotency;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Makes a controller method run at most once per caller and {@code Idempotency-Key} header.
 * Repeats get the stored response.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Idempotent {

    /** Stable name of the operation. Defaults to the HTTP method and path pattern. */
    String operation() default "";

    /** What to do when an earlier attempt started but its outcome is unknown. */
    UnfinishedPolicy onUnfinished() default UnfinishedPolicy.REJECT;

    /**
     * Exceptions that prove nothing happened, so the same key may be tried again.
     * List an exception only if it can never be thrown after money moved.
     */
    Class<? extends Throwable>[] releaseOn() default {};
}
