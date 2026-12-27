package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.store.StoredResponse;

/** Leaves the controller proxy without running the handler. ReplayAndErrorResolver turns it into the response. */
final class ReplaySignal extends RuntimeException {

    private final transient StoredResponse response;

    ReplaySignal(StoredResponse response) {
        super("Replaying a stored response", null, false, false);
        this.response = response;
    }

    StoredResponse response() {
        return response;
    }
}
