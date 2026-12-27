package io.libraryhub.audit.sample;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import java.math.BigDecimal;

@Entity
class Loan {

    @Id
    private String id;
    private BigDecimal creditLimit;
    private String mobile;

    protected Loan() {
    }

    Loan(String id, BigDecimal creditLimit, String mobile) {
        this.id = id;
        this.creditLimit = creditLimit;
        this.mobile = mobile;
    }

    void changeLimit(BigDecimal newLimit) {
        this.creditLimit = newLimit;
    }

    BigDecimal creditLimit() {
        return creditLimit;
    }

    String mobile() {
        return mobile;
    }
}
