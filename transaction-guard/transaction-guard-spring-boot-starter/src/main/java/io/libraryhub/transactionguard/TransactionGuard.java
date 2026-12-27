package io.libraryhub.transactionguard;

import io.libraryhub.transactionguard.TransactionGuardProperties.Mode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.PatternMatchUtils;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Finds remote calls made while this thread holds a database connection. */
public class TransactionGuard {

    private static final Logger log = LoggerFactory.getLogger(TransactionGuard.class);
    private static final int MAX_REMEMBERED = 200;
    private static final int MAX_FRAMES = 4;
    private static final String WAITING_ADVICE = "call before the transaction begins or after it ends. "
            + "While you wait, the connection is taken from the pool; and a rollback cannot undo the call";
    private static final String AFTER_COMMIT_ADVICE = "run it on another thread. The commit is done, but the connection "
            + "goes back to the pool only when all after-commit callbacks have finished";
    private static final String MESSAGE_ADVICE = "save the message in an outbox table instead. "
            + "Consumers can receive it before the commit, or even if the transaction rolls back";

    private static final List<String> NOT_APPLICATION_CODE = List.of("io.libraryhub.transactionguard.", "org.springframework.", "java.",
            "jdk.", "sun.", "com.sun.", "jakarta.", "org.apache.", "reactor.", "feign.", "io.micrometer.", "kotlin.");

    private final TransactionGuardProperties properties;
    private final Mode mode;
    private final List<ViolationListener> listeners;
    private final Deque<Violation> recent = new ArrayDeque<>();
    private final Map<String, Long> lastWarned = new HashMap<>();

    TransactionGuard(TransactionGuardProperties properties, List<ViolationListener> listeners) {
        this.properties = properties;
        this.mode = properties.effectiveMode();
        this.listeners = listeners;
    }

    /** For a client that is not recognised by itself: call this just before the remote call. */
    public void check(String call) {
        check(call, false);
    }

    void checkHttp(String method, URI uri) {
        if (mode != Mode.OFF && !OpenTransaction.onThisThread().isEmpty()) {
            check("HTTP " + method + " " + uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort()), false);
        }
    }

    /** Sending does not wait for the broker, so it is fine after the commit. */
    void checkMessage(String call) {
        check(call, true);
    }

    private void check(String call, boolean message) {
        if (mode == Mode.OFF) {
            return;
        }
        List<OpenTransaction> open = OpenTransaction.onThisThread().stream()
                .filter(transaction -> !transaction.startedByTest() && !matches(properties.ignoredTransactions(), transaction.name()))
                .toList();
        if (open.isEmpty() || matches(properties.ignoredCalls(), call)) {
            return;
        }
        boolean afterCommit = open.stream().allMatch(OpenTransaction::committing);
        if (afterCommit && (message || !properties.checkAfterCommit())) {
            return;
        }
        report(new Violation(call, open.stream().map(OpenTransaction::name).collect(Collectors.joining(" inside ")),
                situation(open.get(0), afterCommit), applicationFrames(),
                afterCommit ? AFTER_COMMIT_ADVICE : message ? MESSAGE_ADVICE : WAITING_ADVICE));
    }

    private static String situation(OpenTransaction transaction, boolean afterCommit) {
        String state = afterCommit ? "committed, but callbacks still running"
                : TransactionSynchronizationManager.isActualTransactionActive() ? "active" : "suspended, but not finished";
        return state + ", begun " + transaction.ageMillis() + " ms ago";
    }

    private void report(Violation violation) {
        if (mode == Mode.FAIL) {
            remember(violation);
            notifyListeners(violation);
            throw new RemoteCallInTransactionError(violation);
        }
        notifyListeners(violation);
        if (isNews(violation)) {
            remember(violation);
            log.warn("{}", violation);
        }
    }

    private void notifyListeners(Violation violation) {
        for (ViolationListener listener : listeners) {
            try {
                listener.onViolation(violation);
            } catch (RuntimeException e) { // reporting must never break the application
                log.warn("ViolationListener failed", e);
            }
        }
    }

    /** One busy endpoint must not flood the log. */
    private synchronized boolean isNews(Violation violation) {
        String key = violation.call() + violation.transaction() + violation.calledFrom();
        long now = System.nanoTime();
        Long last = lastWarned.get(key);
        if (last != null && now - last < properties.repeatWarningAfter().toNanos()) {
            return false;
        }
        if (lastWarned.size() >= MAX_REMEMBERED) {
            lastWarned.clear();
        }
        lastWarned.put(key, now);
        return true;
    }

    private synchronized void remember(Violation violation) {
        recent.addLast(violation);
        if (recent.size() > MAX_REMEMBERED) {
            recent.removeFirst();
        }
    }

    /** The latest violations, oldest first. In WARN mode a repeated one is listed once. */
    public synchronized List<Violation> violations() {
        return List.copyOf(recent);
    }

    /** Forgets the violations so far. A test that provokes one on purpose must call this. */
    public synchronized void clear() {
        recent.clear();
        lastWarned.clear();
    }

    boolean failing() {
        return mode == Mode.FAIL;
    }

    private static boolean matches(List<String> patterns, String text) {
        return !patterns.isEmpty() && PatternMatchUtils.simpleMatch(patterns.toArray(String[]::new), text);
    }

    private static List<String> applicationFrames() {
        return StackWalker.getInstance().walk(frames -> frames
                .filter(frame -> !frame.getClassName().contains("$$") && !frame.getClassName().contains("$Proxy")
                        && NOT_APPLICATION_CODE.stream().noneMatch(frame.getClassName()::startsWith))
                .limit(MAX_FRAMES).map(frame -> frame.toStackTraceElement().toString()).toList());
    }
}
