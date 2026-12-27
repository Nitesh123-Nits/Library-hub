package io.libraryhub.audit.sample;

import org.springframework.data.jpa.repository.JpaRepository;

interface LoanRepository extends JpaRepository<Loan, String> {
}
