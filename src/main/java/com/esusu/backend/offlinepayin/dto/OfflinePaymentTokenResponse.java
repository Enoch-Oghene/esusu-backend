package com.esusu.backend.offlinepayin.dto;

import com.esusu.backend.offlinepayin.OfflinePaymentTokenStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OfflinePaymentTokenResponse(
        UUID id,
        UUID userId,
        UUID groupId,
        String monnifyProductCode,
        String paymentRecipientId,
        String paymentRecipientDescription,
        BigDecimal amount,
        OfflinePaymentTokenStatus status,
        boolean reusable,
        Instant expiryDate,
        Instant consumedAt,
        String consumedTxnReference,
        Instant createdAt
) {
}
