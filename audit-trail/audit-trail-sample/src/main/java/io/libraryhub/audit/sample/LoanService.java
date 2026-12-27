package io.libraryhub.audit.sample;

import io.libraryhub.audit.Audited;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
class LoanService {

    private final LoanRepository loans;

    LoanService(LoanRepository loans) {
        this.loans = loans;
    }

    @Transactional
    @Audited(action = "LIMIT_CHANGED", entityType = "LOAN", entityId = "#loanId", reason = "#reason")
    public void changeLimit(String loanId, BigDecimal newLimit, String reason) {
        loans.findById(loanId).orElseThrow().changeLimit(newLimit);
    }
}
