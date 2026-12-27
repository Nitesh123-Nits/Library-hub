package io.libraryhub.audit.sample;

import io.libraryhub.audit.AuditMasked;
import io.libraryhub.audit.AuditSource;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
class LoanAuditSource implements AuditSource {

    private final LoanRepository loans;

    LoanAuditSource(LoanRepository loans) {
        this.loans = loans;
    }

    @Override
    public String entityType() {
        return "LOAN";
    }

    @Override
    public Object snapshot(String loanId) {
        return loans.findById(loanId).map(loan -> new Snapshot(loan.creditLimit(), loan.mobile())).orElse(null);
    }

    private record Snapshot(BigDecimal creditLimit, @AuditMasked String mobile) {
    }
}
