package com.esusu.backend.invoice.dto;

import com.esusu.backend.invoice.InvoiceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record InvoiceResponse(
        UUID id,
        UUID groupId,
        UUID recipientUserId,
        UUID issuedByUserId,
        String invoiceReference,
        BigDecimal amount,
        String description,
        InvoiceStatus status,
        String checkoutUrl,
        String bankAccountNumber,
        String bankAccountName,
        String bankName,
        String bankCode,
        Instant expiryDate,
        Instant paidAt,
        Instant cancelledAt,
        String failureReason,
        Instant createdAt
) {
}
