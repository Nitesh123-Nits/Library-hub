package io.libraryhub.outbox;

import java.util.concurrent.CompletableFuture;

@FunctionalInterface
interface OutboxSender {

    /** Completes when the broker has stored the event, and fails within the send timeout otherwise. */
    CompletableFuture<?> send(PendingEvent event);
}
