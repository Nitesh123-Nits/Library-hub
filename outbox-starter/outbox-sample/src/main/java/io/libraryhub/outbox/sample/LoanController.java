package io.libraryhub.outbox.sample;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
class LoanController {

    private final LoanService service;
    private final JdbcTemplate jdbc;

    LoanController(LoanService service, JdbcTemplate jdbc) {
        this.service = service;
        this.jdbc = jdbc;
    }

    @PostMapping("/loans/{loanId}/disburse")
    String disburse(@PathVariable String loanId, @RequestParam BigDecimal amount) {
        return service.disburse(loanId, amount);
    }

    @GetMapping("/ledger")
    List<Map<String, Object>> ledger() {
        return jdbc.queryForList("SELECT * FROM ledger_entry");
    }
}
