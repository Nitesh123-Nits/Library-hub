package io.libraryhub.guardtest;

import io.libraryhub.guardtest.GuardTestApplication.Inner;
import io.libraryhub.guardtest.GuardTestApplication.Outer;
import io.libraryhub.transactionguard.RemoteCallInTransactionError;
import io.libraryhub.transactionguard.TransactionGuardTestListener;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestContextManager;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A test that passes although the application hid the mistake would be worthless. */
class SwallowedViolationTest {

    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, classes = GuardTestApplication.class)
    static class SomeonesTest {
        public void test() {
        }
    }

    @Test
    void theTestFailsEvenIfTheApplicationCaughtTheError() throws Exception {
        TestContextManager manager = new TestContextManager(SomeonesTest.class);
        assertThat(manager.getTestExecutionListeners()).hasAtLeastOneElementOfType(TransactionGuardTestListener.class);
        SomeonesTest test = new SomeonesTest();
        Method method = SomeonesTest.class.getMethod("test");
        manager.prepareTestInstance(test);
        Outer outer = manager.getTestContext().getApplicationContext().getBean(Outer.class);
        Inner inner = manager.getTestContext().getApplicationContext().getBean(Inner.class);

        manager.beforeTestMethod(test, method);
        outer.inTransaction(() -> {
            try {
                inner.callPartner();
            } catch (Throwable hidden) {
                // a fallback such as many applications have
            }
        });
        assertThatThrownBy(() -> manager.afterTestMethod(test, method, null)).isInstanceOf(RemoteCallInTransactionError.class);

        manager.beforeTestMethod(test, method);
        outer.payAndPublish(); // Spring itself hides errors from after-commit listeners
        assertThatThrownBy(() -> manager.afterTestMethod(test, method, null)).hasMessageContaining("committed");

        manager.beforeTestMethod(test, method);
        manager.afterTestMethod(test, method, null); // the next test starts clean
    }
}
