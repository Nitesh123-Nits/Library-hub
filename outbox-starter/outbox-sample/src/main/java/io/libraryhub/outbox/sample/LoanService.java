package io.libraryhub.outbox.sample;

import io.libraryhub.outbox.Outbox;
import io.libraryhub.outbox.OutboxMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
class LoanService {

    static final String TOPIC = "loan-events";

    private final JdbcTemplate jdbc;
    private final Outbox outbox;

    LoanService(JdbcTemplate jdbc, Outbox outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    @Transactional
    public String disburse(String loanId, BigDecimal amount) {
        jdbc.update("INSERT INTO loan (id, amount, status) VALUES (?, ?, 'DISBURSED')", loanId, amount);
        return outbox.publish(new OutboxMessage(TOPIC, loanId, "LOAN_DISBURSED", new LoanDisbursed(loanId, amount)));
    }

    record LoanDisbursed(String loanId, BigDecimal amount) {
    }
}
