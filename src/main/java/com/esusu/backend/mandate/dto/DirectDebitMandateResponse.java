package com.esusu.backend.mandate.dto;

import com.esusu.backend.mandate.MandateStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record DirectDebitMandateResponse(
        UUID id,
        UUID userId,
        String merchantReference,
        String monnifyMandateCode,
        MandateStatus status,
        BigDecimal mandateAmount,
        String description,
        String payerAccountNumber,
        String payerAccountBankCode,
        String payerAccountName,
        String authorizationLink,
        String authorizationMessage,
        Instant startDate,
        Instant endDate,
        Instant activatedAt,
        Instant cancelledAt,
        String failureReason,
        Instant createdAt
) {
}
