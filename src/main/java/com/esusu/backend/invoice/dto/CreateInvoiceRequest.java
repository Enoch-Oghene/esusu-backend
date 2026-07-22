package com.esusu.backend.invoice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Request body for {@code POST /api/v1/groups/{groupId}/invoices}. The
 * group admin picks a target member, an amount, an expiry date, and a
 * short description. Monnify allows expiries up to 6 months out — we
 * don't enforce that lower bound here, we let Monnify surface any
 * rejection.
 */
public record CreateInvoiceRequest(

        @NotNull
        UUID recipientUserId,

        @NotNull
        @DecimalMin(value = "50.00", message = "Amount must be at least ₦50")
        BigDecimal amount,

        @NotNull
        @Future(message = "Expiry must be in the future")
        Instant expiryDate,

        @Size(max = 255)
        String description
) {
}
