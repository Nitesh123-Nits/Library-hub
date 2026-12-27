package io.libraryhub.transactionguard;

import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.util.ClassUtils;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * A database transaction this thread has begun and not finished.
 *
 * <p>Kept here rather than asked from TransactionSynchronizationManager, which does not show two cases where the
 * connection is still held: an outer transaction that is suspended, and the callbacks that run after a commit.
 */
final class OpenTransaction {

    private static final ThreadLocal<Deque<OpenTransaction>> OPEN = ThreadLocal.withInitial(ArrayDeque::new);

    private final TransactionExecution execution;
    private final String name;
    private final boolean startedByTest;
    private final long startedAt = System.nanoTime();
    private boolean committing;

    private OpenTransaction(TransactionExecution execution) {
        this.execution = execution;
        this.name = execution.getTransactionName().isEmpty() ? "(unnamed)" : execution.getTransactionName();
        this.startedByTest = TestTransactions.isStarting();
    }

    String name() {
        return name;
    }

    boolean startedByTest() {
        return startedByTest;
    }

    /** The commit has begun, so only after-commit callbacks can still run application code. */
    boolean committing() {
        return committing;
    }

    long ageMillis() {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    /** Innermost first. */
    static List<OpenTransaction> onThisThread() {
        Deque<OpenTransaction> open = OPEN.get();
        if (open.isEmpty()) {
            OPEN.remove();
            return List.of();
        }
        return List.copyOf(open);
    }

    /** Registered on every transaction manager. */
    static final class Tracker implements TransactionExecutionListener {

        @Override
        public void afterBegin(TransactionExecution transaction, Throwable beginFailure) {
            if (beginFailure == null) {
                OPEN.get().push(new OpenTransaction(transaction));
            }
        }

        @Override
        public void beforeCommit(TransactionExecution transaction) {
            for (OpenTransaction open : OPEN.get()) {
                if (open.execution == transaction) {
                    open.committing = true;
                }
            }
        }

        @Override
        public void afterCommit(TransactionExecution transaction, Throwable commitFailure) {
            finished(transaction);
        }

        @Override
        public void afterRollback(TransactionExecution transaction, Throwable rollbackFailure) {
            finished(transaction);
        }

        /** Also drops anything begun after it, so that one missed notification cannot leave a thread marked for ever. */
        private static void finished(TransactionExecution transaction) {
            Deque<OpenTransaction> open = OPEN.get();
            if (open.stream().anyMatch(candidate -> candidate.execution == transaction)) {
                while (open.pop().execution != transaction) {
                    // keep dropping
                }
            }
            if (open.isEmpty()) {
                OPEN.remove();
            }
        }
    }

    /** A test's own @Transactional exists only to roll its data back, and says nothing about the application. */
    private static final class TestTransactions {

        private static final String STARTER = "org.springframework.test.context.transaction.TransactionContext";
        private static final boolean PRESENT = ClassUtils.isPresent(STARTER, OpenTransaction.class.getClassLoader());

        static boolean isStarting() {
            return PRESENT && StackWalker.getInstance().walk(frames -> frames.limit(20).anyMatch(frame -> frame.getClassName().equals(STARTER)));
        }
    }
}
