package io.libraryhub.idempotency.store;

/** What a repeat of the request receives. */
public record StoredResponse(int status, String contentType, String location, byte[] body) {
}
