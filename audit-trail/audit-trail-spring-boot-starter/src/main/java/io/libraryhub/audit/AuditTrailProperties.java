package io.libraryhub.audit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Map;

/**
 * Settings under {@code audit-trail}.
 *
 * @param keys             HMAC secrets by ID, each at least 32 bytes in Base64. Keep old ones: they verify old rows
 * @param activeKey        ID of the key that signs new rows
 * @param correlationIdKey MDC entry stored as the correlation ID
 */
@ConfigurationProperties("audit-trail")
public record AuditTrailProperties(@DefaultValue Map<String, String> keys, String activeKey,
                                   @DefaultValue("traceId") String correlationIdKey) {
}
