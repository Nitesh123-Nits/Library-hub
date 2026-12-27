package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.UnfinishedPolicy;

/** The running request's hold on a key. */
record Attempt(String recordId, String owner, String operation, UnfinishedPolicy policy) {

    static final String REQUEST_ATTRIBUTE = Attempt.class.getName();
}
