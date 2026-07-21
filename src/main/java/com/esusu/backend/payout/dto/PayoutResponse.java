package com.esusu.backend.payout.dto;

import com.esusu.backend.payout.PayoutMethod;
import com.esusu.backend.payout.PayoutStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Read shape for a payout row. Shape stays stable across the lifecycle;
 * fields that don't apply yet (executedAt, monnifyTransferReference,
 * paycode, failure fields) are simply null.
 *
 * <p>For PAYCODE payouts the {@code paycode} field carries the 12-digit
 * cash pickup code once execution completes. For SINGLE_TRANSFER it stays
 * null. Clients render accordingly.
 */
public record PayoutResponse(
        UUID id,
        UUID groupId,
        UUID recipientUserId,
        BigDecimal amount,
        LocalDate scheduledDate,
        Instant executedAt,
        PayoutStatus status,
        PayoutMethod method,
        String monnifyTransferReference,
        String paycode,
        String failureCode,
        String failureReason,
        Instant createdAt
) {
}
