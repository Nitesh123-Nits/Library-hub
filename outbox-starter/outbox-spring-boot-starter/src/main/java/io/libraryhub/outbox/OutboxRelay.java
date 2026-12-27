package io.libraryhub.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Sends saved events in order, on one thread, on one instance at a time.
 *
 * <p>An event is marked as sent only after Kafka confirms it. A crash in between sends it again: at least once, never lost.
 * A failed event is retried for ever and holds back only later events with the same key.
 */
class OutboxRelay implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxStore store;
    private final OutboxSender sender;
    private final OutboxProperties properties;
    private final Clock clock;
    private final String owner = UUID.randomUUID().toString();
    private final Object pause = new Object();
    private volatile Thread thread;

    OutboxRelay(OutboxStore store, OutboxSender sender, OutboxProperties properties, Clock clock) {
        this.store = store;
        this.sender = sender;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void start() {
        store.createLeaseIfMissing();
        Thread relay = new Thread(this::run, "outbox-relay");
        relay.setDaemon(true);
        thread = relay;
        relay.start();
    }

    @Override
    public void stop() {
        Thread relay = thread;
        thread = null;
        synchronized (pause) {
            pause.notifyAll();
        }
        try {
            relay.join(properties.sendTimeout().multipliedBy(2).toMillis());
            if (!relay.isAlive()) {
                store.releaseLease(owner); // lets another instance continue at once
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.warn("Could not release the outbox lease; another instance takes over when it ends", e);
        }
    }

    @Override
    public boolean isRunning() {
        return thread != null;
    }

    private void run() {
        while (isRunning()) {
            boolean more = false;
            try {
                more = relayOnce();
            } catch (RuntimeException e) { // e.g. the database is down; an escaping exception would end the relay
                log.warn("Outbox relay failed; will try again", e);
            }
            if (!more) {
                pause();
            }
        }
    }

    private void pause() {
        synchronized (pause) {
            if (isRunning()) {
                try {
                    pause.wait(properties.pollInterval().toMillis());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    thread = null;
                }
            }
        }
    }

    /** @return true if a full batch was read, so more may be waiting */
    boolean relayOnce() {
        if (!holdLease()) {
            return false;
        }
        List<PendingEvent> batch = store.due(clock.millis(), properties.batchSize());
        Map<PendingEvent.OrderKey, Deque<PendingEvent>> queues = new LinkedHashMap<>();
        batch.forEach(event -> queues.computeIfAbsent(event.orderKey(), key -> new ArrayDeque<>()).add(event));

        // Each round sends the first event of every key at the same time, and waits. So keys do not wait for each
        // other, and an event never overtakes an earlier one with its key.
        while (!queues.isEmpty()) {
            if (!holdLease()) {
                log.warn("Lost the outbox lease; another instance continues");
                return false;
            }
            sendRound(queues);
        }
        return batch.size() == properties.batchSize();
    }

    private void sendRound(Map<PendingEvent.OrderKey, Deque<PendingEvent>> queues) {
        long stopSending = System.nanoTime() + properties.sendTimeout().toNanos();
        Map<PendingEvent, CompletableFuture<?>> sending = new LinkedHashMap<>();
        for (Deque<PendingEvent> queue : queues.values()) {
            if (System.nanoTime() - stopSending > 0) {
                break; // Kafka is blocking; the round must end well before the lease does
            }
            PendingEvent event = queue.remove();
            sending.put(event, send(event));
        }

        List<PendingEvent> sent = new ArrayList<>();
        long deadline = System.nanoTime() + properties.sendTimeout().multipliedBy(2).toNanos();
        sending.forEach((event, future) -> {
            try {
                future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                sent.add(event);
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                failed(event, e.getCause() == null ? e : e.getCause());
                queues.remove(event.orderKey());
            }
        });
        if (!sent.isEmpty()) {
            store.markPublished(sent, clock.millis());
        }
        queues.values().removeIf(Deque::isEmpty);
    }

    private CompletableFuture<?> send(PendingEvent event) {
        try {
            return sender.send(event);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private void failed(PendingEvent event, Throwable cause) {
        long backoff = Math.min(properties.maxBackoff().toMillis(), 1000L << Math.min(event.attempts(), 20));
        store.markFailed(event, clock.millis() + backoff, cause.toString());
        log.warn("Could not send event {} ({}) to {}, attempt {}; next in {} ms: {}", event.eventId(), event.type(),
                event.topic(), event.attempts() + 1, backoff, cause.toString());
    }

    private boolean holdLease() {
        long now = clock.millis();
        return store.acquireOrRenewLease(owner, now, now + properties.lease().toMillis());
    }
}
