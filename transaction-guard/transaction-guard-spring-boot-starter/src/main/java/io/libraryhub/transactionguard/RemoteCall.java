package io.libraryhub.transactionguard;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a bean's method, or all of a class's, as calling another system: for clients that are not recognised by
 * themselves, such as S3, gRPC, mail or a vendor SDK.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface RemoteCall {

    /** What is called, such as "S3". Defaults to the class and method. */
    String value() default "";
}
