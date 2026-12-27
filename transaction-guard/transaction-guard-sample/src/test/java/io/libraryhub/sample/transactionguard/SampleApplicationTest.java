package io.libraryhub.sample.transactionguard;

import io.libraryhub.transactionguard.RemoteCallInTransactionError;
import io.libraryhub.transactionguard.TransactionGuard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What a service gets for free: its ordinary tests now fail when it makes the mistake. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SampleApplicationTest {

    @Autowired
    LoanService loans;
    @Autowired
    TransactionGuard guard;

    @Test
    void theRightWayPasses() {
        loans.disburseOutsideTransaction();
    }

    @Test
    void theWrongWayFails() {
        assertThatThrownBy(loans::disburseInsideTransaction).isInstanceOf(RemoteCallInTransactionError.class)
                .hasMessageContaining("LoanService.disburseInsideTransaction");
        guard.clear(); // it was on purpose
    }
}
