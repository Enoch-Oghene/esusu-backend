package com.esusu.backend.subaccount.dto;

import com.esusu.backend.subaccount.SubAccountStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SubAccountResponse(
        UUID id,
        UUID groupId,
        UUID userId,
        String monnifySubAccountCode,
        String label,
        String bankCode,
        String bankName,
        String accountNumber,
        String accountName,
        String email,
        BigDecimal defaultSplitPercentage,
        SubAccountStatus status,
        Instant createdAt
) {
}
