package io.libraryhub.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings under {@code outbox}.
 *
 * @param relayEnabled    false on instances that should only write events
 * @param pollInterval    pause when there is nothing to send
 * @param batchSize       most events read at once
 * @param sendTimeout     how long Kafka may take to confirm an event
 * @param lease           how long the active relay may be silent before another instance takes over
 * @param maxBackoff      longest pause between attempts for one key
 * @param maxPayloadBytes larger events are refused when published. Keep it below the topic's max.message.bytes
 * @param outboxRetention how long sent events are kept
 * @param inboxRetention  how long handled event IDs are kept. Must exceed the topic's retention, or a replay runs twice
 */
@ConfigurationProperties("outbox")
public record OutboxProperties(
        @DefaultValue("true") boolean relayEnabled,
        @DefaultValue("500ms") Duration pollInterval,
        @DefaultValue("200") int batchSize,
        @DefaultValue("10s") Duration sendTimeout,
        @DefaultValue("60s") Duration lease,
        @DefaultValue("5m") Duration maxBackoff,
        @DefaultValue("900000") int maxPayloadBytes,
        @DefaultValue("3d") Duration outboxRetention,
        @DefaultValue("30d") Duration inboxRetention) {

    public OutboxProperties {
        if (sendTimeout.toMillis() < 1000 || lease.compareTo(sendTimeout.multipliedBy(5)) < 0) {
            throw new IllegalArgumentException("outbox.send-timeout must be at least 1s, and outbox.lease at least 5 times as long");
        }
        if (batchSize < 1 || pollInterval.toMillis() < 1) {
            throw new IllegalArgumentException("outbox.batch-size and outbox.poll-interval must be positive");
        }
    }
}
