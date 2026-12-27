package io.libraryhub.idempotency;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings under {@code idempotency}.
 *
 * @param headerName      request header that carries the key
 * @param tableName       table holding the keys
 * @param lease           how long a request may run before it is considered dead; must exceed the slowest request
 * @param retention       how long finished keys are kept; must exceed the longest client or queue retry
 * @param cleanupInterval how often old finished keys are deleted; zero disables deletion
 */
@ConfigurationProperties("idempotency")
public record IdempotencyProperties(
        @DefaultValue("Idempotency-Key") String headerName,
        @DefaultValue("idempotency_record") String tableName,
        @DefaultValue("5m") Duration lease,
        @DefaultValue("7d") Duration retention,
        @DefaultValue("1h") Duration cleanupInterval) {

    public IdempotencyProperties {
        if (!tableName.matches("[A-Za-z0-9_.]+")) {
            throw new IllegalArgumentException("idempotency.table-name must be a plain table name");
        }
        if (lease.isNegative() || lease.isZero() || retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("idempotency.lease and idempotency.retention must be positive");
        }
    }
}
