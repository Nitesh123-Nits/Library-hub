package io.libraryhub.idempotency.store;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Deletes finished keys after the retention period. Harmless when several instances run it at once. */
public class CompletedRecordCleaner implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(CompletedRecordCleaner.class);

    private final IdempotencyStore store;
    private final Duration retention;
    private final Clock clock;
    private final ScheduledExecutorService executor;

    public CompletedRecordCleaner(IdempotencyStore store, Duration retention, Duration interval, Clock clock) {
        this.store = store;
        this.retention = retention;
        this.clock = clock;
        this.executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "idempotency-cleaner");
            thread.setDaemon(true);
            return thread;
        });
        if (interval.toMillis() > 0) {
            executor.scheduleWithFixedDelay(this::clean, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    void clean() {
        try {
            int deleted = store.deleteCompletedBefore(clock.instant().minus(retention));
            log.debug("Deleted {} old idempotency records", deleted);
        } catch (RuntimeException e) { // an escaping exception would end the schedule
            log.warn("Could not delete old idempotency records; will try again", e);
        }
    }

    @Override
    public void destroy() {
        executor.shutdownNow();
    }
}
