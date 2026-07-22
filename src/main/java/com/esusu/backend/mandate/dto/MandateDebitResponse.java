package com.esusu.backend.mandate.dto;

import com.esusu.backend.mandate.MandateDebitStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record MandateDebitResponse(
        UUID id,
        UUID mandateId,
        String paymentReference,
        BigDecimal amount,
        String narration,
        String monnifyTxnRef,
        MandateDebitStatus status,
        String failureReason,
        UUID contributionId,
        UUID loanId,
        Instant completedAt,
        Instant createdAt
) {
}
