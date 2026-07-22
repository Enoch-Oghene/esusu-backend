package com.esusu.backend.bulkpayout.dto;

import com.esusu.backend.bulkpayout.BulkPayoutItemStatus;
import com.esusu.backend.bulkpayout.BulkPayoutStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BulkPayoutResponse(
        UUID id,
        UUID groupId,
        UUID initiatedByUserId,
        String batchReference,
        String title,
        String narration,
        BigDecimal totalAmount,
        BulkPayoutStatus status,
        String monnifyBatchStatus,
        Integer totalTxns,
        Integer successfulTxns,
        Integer failedTxns,
        Instant completedAt,
        String failureReason,
        Instant createdAt,
        List<Item> items
) {
    public record Item(
            UUID id,
            UUID recipientUserId,
            String itemReference,
            BigDecimal amount,
            String narration,
            String destinationAccountNumber,
            String destinationBankCode,
            BulkPayoutItemStatus status,
            String failureReason
    ) {
    }
}
