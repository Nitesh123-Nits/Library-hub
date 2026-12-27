package io.libraryhub.transactionguard;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.ClassUtils;

import java.time.Duration;
import java.util.List;

/**
 * Settings under {@code transaction-guard}.
 *
 * @param mode                AUTO fails in tests and warns everywhere else
 * @param checkAfterCommit    also report calls from after-commit callbacks, which still hold the connection
 * @param ignoredTransactions transaction names to skip, with * as a wildcard: *.LegacyService.*
 * @param ignoredCalls        calls to skip, with * as a wildcard: HTTP * http://localhost*
 * @param repeatWarningAfter  how long to stay quiet about the same violation
 */
@ConfigurationProperties("transaction-guard")
public record TransactionGuardProperties(
        @DefaultValue("AUTO") Mode mode,
        @DefaultValue("true") boolean checkAfterCommit,
        @DefaultValue List<String> ignoredTransactions,
        @DefaultValue List<String> ignoredCalls,
        @DefaultValue("1h") Duration repeatWarningAfter) {

    public enum Mode {AUTO, WARN, FAIL, OFF}

    /** AUTO goes by spring-test, which is on the classpath of tests and never in a packaged application. */
    Mode effectiveMode() {
        if (mode != Mode.AUTO) {
            return mode;
        }
        return ClassUtils.isPresent("org.springframework.test.context.TestContext", getClass().getClassLoader()) ? Mode.FAIL : Mode.WARN;
    }
}
