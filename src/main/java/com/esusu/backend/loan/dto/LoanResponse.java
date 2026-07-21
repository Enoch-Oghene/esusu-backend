package com.esusu.backend.loan.dto;

import com.esusu.backend.loan.LoanStatus;
import com.esusu.backend.loan.RepaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;


public record LoanResponse(
        UUID id,
        UUID userId,
        UUID groupId,
        BigDecimal principal,
        BigDecimal interestRate,
        int termMonths,
        LoanStatus status,
        Instant disbursedAt,
        String monnifyDisbursementReference,
        int missedRepaymentCount,
        Instant createdAt,
        List<LoanRepaymentResponse> repayments
) {

    public record LoanRepaymentResponse(
            UUID id,
            int installmentNumber,
            LocalDate dueDate,
            BigDecimal amount,
            Instant paidAt,
            RepaymentStatus status
    ) {
    }
}
