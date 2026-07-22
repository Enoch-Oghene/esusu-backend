package com.esusu.backend.refund.dto;

import com.esusu.backend.refund.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RefundResponse(
        UUID id,
        UUID contributionId,
        UUID groupId,
        UUID initiatedByUserId,
        String refundReference,
        String transactionReference,
        BigDecimal amount,
        String reason,
        String customerNote,
        String destinationAccountNumber,
        String destinationAccountBankCode,
        RefundStatus status,
        String monnifyRefundStatus,
        String monnifyRefundType,
        String monnifyComment,
        Instant completedAt,
        String failureReason,
        Instant createdAt
) {
}
