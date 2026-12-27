package io.libraryhub.transactionguard;

/** Declare a bean to react to violations, for example to send an alert. Called on the violating thread: be quick. */
@FunctionalInterface
public interface ViolationListener {

    void onViolation(Violation violation);
}
