package com.esusu.backend.paymentlink.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;

public record CreatePaymentLinkRequest(

        /** Nullable — omit for a payer-chooses-amount link. */
        @DecimalMin(value = "50.00", message = "Fixed amount must be at least ₦50")
        BigDecimal amount,

        @Size(max = 255)
        String description,

        /** Nullable — null means "no expiry". */
        Instant expiryDate
) {
}
