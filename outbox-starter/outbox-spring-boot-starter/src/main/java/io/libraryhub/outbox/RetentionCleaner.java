package io.libraryhub.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Deletes sent events and old inbox entries every hour. Unsent events are never deleted. */
class RetentionCleaner implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(RetentionCleaner.class);

    private final OutboxStore outbox;
    private final JdbcInbox inbox;
    private final OutboxProperties properties;
    private final Clock clock;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "outbox-cleaner");
        thread.setDaemon(true);
        return thread;
    });

    RetentionCleaner(OutboxStore outbox, JdbcInbox inbox, OutboxProperties properties, Clock clock) {
        this.outbox = outbox;
        this.inbox = inbox;
        this.properties = properties;
        this.clock = clock;
        executor.scheduleWithFixedDelay(this::clean, 60, 60, TimeUnit.MINUTES);
    }

    void clean() {
        try {
            int events = outbox.deletePublishedBefore(clock.millis() - properties.outboxRetention().toMillis());
            int handled = inbox.deleteBefore(clock.millis() - properties.inboxRetention().toMillis());
            log.debug("Deleted {} sent events and {} inbox entries", events, handled);
        } catch (RuntimeException e) { // an escaping exception would end the schedule
            log.warn("Could not clean the outbox tables; will try again", e);
        }
    }

    @Override
    public void destroy() {
        executor.shutdownNow();
    }
}
