package com.esusu.backend.paymentlink.dto;

import com.esusu.backend.paymentlink.PaymentLinkStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentLinkResponse(
        UUID id,
        UUID groupId,
        UUID createdByUserId,
        String publicSlug,
        /** Nullable when the link accepts payer-chosen amounts. */
        BigDecimal amount,
        String description,
        PaymentLinkStatus status,
        Instant expiryDate,
        int paymentCount,
        BigDecimal totalCollected,
        Instant cancelledAt,
        Instant createdAt
) {
}
