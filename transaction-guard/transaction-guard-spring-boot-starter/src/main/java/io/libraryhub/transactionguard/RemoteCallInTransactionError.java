package io.libraryhub.transactionguard;

/** Thrown in FAIL mode. An Error, so that a fallback which catches Exception does not hide the mistake from a test. */
public final class RemoteCallInTransactionError extends AssertionError {

    RemoteCallInTransactionError(Violation violation) {
        super(violation.toString());
    }
}
