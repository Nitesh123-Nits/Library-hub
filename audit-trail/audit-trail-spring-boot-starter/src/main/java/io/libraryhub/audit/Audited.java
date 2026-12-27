package io.libraryhub.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Records who changed what, in the same transaction as the change. The method must run in a transaction.
 * If the audit row cannot be written, the change is rolled back too.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Audited {

    /** What was done, such as LOAN_LIMIT_CHANGED. */
    String action();

    /** Kind of thing changed. An {@link AuditSource} for this type supplies its state before and after. */
    String entityType();

    /**
     * SpEL expression for the ID, such as {@code #loanId}. For something the method creates, use its return
     * value: {@code #result.id}.
     */
    String entityId();

    /** SpEL expression for why it was done, such as {@code #request.reason}. */
    String reason() default "";
}
