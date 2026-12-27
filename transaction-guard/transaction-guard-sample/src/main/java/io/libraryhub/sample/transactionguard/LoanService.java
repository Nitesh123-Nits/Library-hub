package io.libraryhub.sample.transactionguard;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class LoanService {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final BankClient bank;

    LoanService(JdbcTemplate jdbc, TransactionTemplate transaction, BankClient bank) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.bank = bank;
    }

    /** Wrong: waits for the bank while holding one of the few database connections. */
    @Transactional
    public void disburseInsideTransaction() {
        long id = save();
        bank.transfer(id);
        markPaid(id);
    }

    /** Right: two short transactions with the slow call between them. */
    public void disburseOutsideTransaction() {
        Long id = transaction.execute(status -> save());
        bank.transfer(id);
        transaction.executeWithoutResult(status -> markPaid(id));
    }

    private long save() {
        return jdbc.queryForObject("SELECT id FROM FINAL TABLE (INSERT INTO loan (status) VALUES ('PENDING'))", Long.class);
    }

    private void markPaid(long id) {
        jdbc.update("UPDATE loan SET status = 'PAID' WHERE id = ?", id);
    }
}
