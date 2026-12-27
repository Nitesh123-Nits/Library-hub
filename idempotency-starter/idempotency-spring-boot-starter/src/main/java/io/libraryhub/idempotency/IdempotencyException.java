package io.libraryhub.idempotency;

/** The request was not run, for a reason to do with its idempotency key. */
public class IdempotencyException extends RuntimeException {

    public enum Code {
        IDEMPOTENCY_KEY_MISSING(400, "Send an Idempotency-Key header"),
        IDEMPOTENCY_KEY_INVALID(400, "Idempotency-Key must be 1 to 128 visible ASCII characters"),
        IDEMPOTENCY_KEY_REUSED(422, "This Idempotency-Key was already used with a different request"),
        IDEMPOTENCY_IN_PROGRESS(409, "The same request is still being processed; retry shortly with the same key"),
        IDEMPOTENCY_OUTCOME_UNKNOWN(409, "An earlier attempt did not finish cleanly; check its status, do not send it again with a new key"),
        IDEMPOTENCY_STORE_UNAVAILABLE(503, "The request was not started; retry with the same key");

        private final int status;
        private final String message;

        Code(int status, String message) {
            this.status = status;
            this.message = message;
        }

        public int status() {
            return status;
        }
    }

    private final Code code;

    public IdempotencyException(Code code) {
        this(code, null);
    }

    public IdempotencyException(Code code, Throwable cause) {
        super(code.message, cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
