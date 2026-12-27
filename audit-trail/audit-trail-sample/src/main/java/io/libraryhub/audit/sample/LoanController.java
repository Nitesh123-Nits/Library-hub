package io.libraryhub.audit.sample;

import io.libraryhub.audit.AuditRecord;
import io.libraryhub.audit.AuditTrail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/loans/{loanId}")
class LoanController {

    private final LoanService service;
    private final AuditTrail auditTrail;

    LoanController(LoanService service, AuditTrail auditTrail) {
        this.service = service;
        this.auditTrail = auditTrail;
    }

    @PutMapping("/limit")
    void changeLimit(@PathVariable String loanId, @RequestBody LimitChange change) {
        service.changeLimit(loanId, change.limit(), change.reason());
    }

    @GetMapping("/history")
    List<AuditRecord> history(@PathVariable String loanId) {
        return auditTrail.history("LOAN", loanId, Long.MAX_VALUE, 50);
    }

    record LimitChange(BigDecimal limit, String reason) {
    }
}
