package com.esusu.backend.loan;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface LoanRepaymentRepository extends JpaRepository<LoanRepayment, UUID> {

    List<LoanRepayment> findByLoanIdOrderByInstallmentNumberAsc(UUID loanId);

    List<LoanRepayment> findByLoanIdIn(List<UUID> loanIds);

    Optional<LoanRepayment> findByLoanIdAndInstallmentNumber(UUID loanId, int installmentNumber);

    Optional<LoanRepayment> findByMonnifyTransactionReference(String monnifyReference);
}
