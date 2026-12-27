package io.libraryhub.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaOutboxSenderTest {

    /** The relay's lease depends on this limit. */
    @Test
    void givesUpWithinTheTimeoutWhenKafkaIsDown() {
        KafkaOutboxSender sender = new KafkaOutboxSender(Map.of("bootstrap.servers", "localhost:1", "transactional.id", "tx",
                "retries", 0, "acks", "1"), Duration.ofSeconds(1), new ObjectMapper());
        long start = System.nanoTime();
        assertThatThrownBy(() -> sender.send(new PendingEvent(1, "e", "loans", "L-1", "TYPE", "{}", null, 0)).get(5, TimeUnit.SECONDS))
                .hasStackTraceContaining("not present in metadata");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
        sender.destroy();
    }
}
