package com.esusu.backend.paymentlink.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Body of {@code POST /api/v1/pay/{slug}/checkout} — supplied by the
 * (unauthenticated) payer landing on our public pay page. Their name
 * + email are shown on the Monnify hosted checkout screen and used
 * for the payment receipt. Amount is required only when the link is
 * "payer chooses" (link has no fixed amount).
 */
public record InitiatePayLinkCheckoutRequest(

        @NotBlank
        @Size(max = 100)
        String customerName,

        @NotBlank
        @Email
        @Size(max = 100)
        String customerEmail,

        /** Only required when the link has no fixed amount. */
        @DecimalMin(value = "50.00", message = "Amount must be at least ₦50")
        BigDecimal amount
) {
}
