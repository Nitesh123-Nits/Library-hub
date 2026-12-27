package io.libraryhub.guardtest;

import io.libraryhub.guardtest.GuardTestApplication.Inner;
import io.libraryhub.guardtest.GuardTestApplication.Outer;
import io.libraryhub.guardtest.GuardTestApplication.Storage;
import io.libraryhub.transactionguard.RemoteCallInTransactionError;
import io.libraryhub.transactionguard.TransactionGuard;
import io.libraryhub.transactionguard.Violation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** No mode is configured: inside a test, AUTO must fail. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, classes = GuardTestApplication.class)
class FailModeTest {

    @Autowired
    Outer outer;
    @Autowired
    Inner inner;
    @Autowired
    Storage storage;
    @Autowired
    TransactionGuard guard;
    @Autowired
    List<RestTemplate> restTemplates;

    @AfterEach
    void forgetViolationsMadeOnPurpose() {
        guard.clear();
    }

    @Test
    void refusesACallInsideATransactionAndExplains() {
        assertViolation(() -> outer.inTransaction(inner::callPartner), "active");

        Violation violation = guard.violations().get(0);
        assertThat(violation.call()).matches("HTTP GET http://localhost:\\d+");
        assertThat(violation.transaction()).endsWith("Outer.inTransaction");
        assertThat(violation.calledFrom().get(0)).contains("Inner.callPartner");
        assertThat(violation.toString()).as("no personal data from the URL").doesNotContain("ABCPE1234F", "9876543210");
    }

    @Test
    void allowsCallsBeforeAndAfterTransactions() {
        outer.withoutTransaction(inner::callPartner);
        outer.inTransaction(() -> {
        });
        assertThatThrownBy(outer::fails).isInstanceOf(IllegalStateException.class);
        inner.callPartner();
        assertThat(guard.violations()).isEmpty();
    }

    /** Spring reports no active transaction here, but the outer one still holds its connection. */
    @Test
    void refusesACallWhileATransactionIsOnlySuspended() {
        assertViolation(() -> outer.suspended(inner::callPartner), "suspended");
    }

    @Test
    void namesEveryOpenTransaction() {
        assertViolation(() -> outer.nestedNew(inner::callPartner), "active");
        assertThat(guard.violations().get(0).transaction()).contains("Inner.requiresNew inside ").endsWith("Outer.nestedNew");
    }

    /**
     * The commit is done, but the connection is not back in the pool yet. Spring swallows what such a listener throws,
     * so the test would pass without TransactionGuardTestListener (see SwallowedViolationTest).
     */
    @Test
    void recordsACallFromAnAfterCommitListener() {
        outer.payAndPublish();
        assertThat(guard.violations()).hasSize(1);
        assertThat(guard.violations().get(0).situation()).startsWith("committed");
    }

    @Test
    void aViolationLeavesNoTraceOnTheThread() {
        assertViolation(() -> outer.nestedNew(inner::callPartner), "active");
        outer.payAndPublish();
        guard.clear();
        inner.callPartner();
        assertThat(guard.violations()).isEmpty();
    }

    @Test
    void coversRestTemplatesHoweverTheyWereMade() {
        assertThat(restTemplates).hasSize(2);
        for (RestTemplate restTemplate : restTemplates) {
            assertThat(restTemplate.getClientHttpRequestInitializers()).hasSize(1);
            assertViolation(() -> outer.inTransaction(() -> restTemplate.delete(inner.url())), "active");
        }
    }

    @Test
    void coversAnnotatedAndManualCalls() {
        storage.upload();
        assertViolation(() -> outer.inTransaction(storage::upload), "active");
        assertThat(guard.violations().get(0).call()).isEqualTo("S3");
        assertViolation(() -> outer.inTransaction(() -> guard.check("SMTP")), "active");
    }

    @Test
    void anotherThreadIsNotAffected() {
        outer.inTransaction(() -> {
            Thread thread = new Thread(inner::callPartner);
            thread.start();
            try {
                thread.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(guard.violations()).isEmpty();
    }

    /** This transaction belongs to the test, not to the application. */
    @Test
    @Transactional
    void aTestsOwnTransactionIsIgnored() {
        inner.callPartner();
        assertThat(guard.violations()).isEmpty();
        assertViolation(() -> outer.nestedNew(inner::callPartner), "active");
        assertThat(guard.violations().get(0).transaction()).endsWith("Inner.requiresNew");
    }

    private void assertViolation(Runnable work, String situation) {
        guard.clear();
        assertThatThrownBy(work::run).isInstanceOf(RemoteCallInTransactionError.class).hasMessageContaining(situation);
        assertThat(guard.violations()).hasSize(1);
    }
}
