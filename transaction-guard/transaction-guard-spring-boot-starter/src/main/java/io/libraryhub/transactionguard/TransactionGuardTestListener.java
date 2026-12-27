package io.libraryhub.transactionguard;

import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

import java.util.List;

/** Fails a Spring test whose violation was swallowed, for example by a catch block or on a server thread. */
public class TransactionGuardTestListener extends AbstractTestExecutionListener {

    @Override
    public void beforeTestMethod(TestContext test) {
        guard(test).forEach(TransactionGuard::clear); // whatever startup or an earlier test left behind
    }

    @Override
    public void afterTestMethod(TestContext test) {
        for (TransactionGuard guard : guard(test)) {
            List<Violation> violations = guard.failing() ? guard.violations() : List.of();
            guard.clear();
            if (!violations.isEmpty() && test.getTestException() == null) {
                throw new RemoteCallInTransactionError(violations.get(0));
            }
        }
    }

    private static List<TransactionGuard> guard(TestContext test) {
        if (!test.hasApplicationContext()) {
            return List.of();
        }
        ApplicationContext application = test.getApplicationContext();
        return application.getBeanProvider(TransactionGuard.class).stream().toList();
    }
}
