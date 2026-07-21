package com.esusu.backend.contribution.dto;

import com.esusu.backend.contribution.ContributionStatus;
import com.esusu.backend.contribution.PaymentMethod;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;


public record ContributionResponse(
        UUID id,
        UUID groupId,
        UUID userId,
        BigDecimal amount,
        LocalDate dueDate,
        Instant paidAt,
        ContributionStatus status,
        PaymentMethod paymentMethod,
        String monnifyTransactionReference,
        /** Only populated for CHECKOUT contributions; consumed by clients to redirect. */
        String checkoutUrl,
        String timing,
        String failureReason,
        Instant createdAt
) {
}
