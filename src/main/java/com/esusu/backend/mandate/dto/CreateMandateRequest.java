package com.esusu.backend.mandate.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Request body for {@code POST /api/v1/mandates}. The user supplies
 * their linked bank details (10-digit NUBAN + NIP bank code) and a
 * maximum-debit ceiling. Once created, the response includes a
 * Monnify authorization link the customer must open to authorize with
 * their bank.
 */
public record CreateMandateRequest(

        /** Payer's 10-digit NUBAN. */
        @NotBlank
        @Pattern(regexp = "\\d{10}", message = "Account number must be 10 digits")
        String payerAccountNumber,

        /** Payer's bank NIP code — e.g. "058" for GTB, "044" for Access. */
        @NotBlank
        @Size(min = 3, max = 16)
        String payerAccountBankCode,

        /** Maximum amount authorized on any single debit. Monnify's practical floor is ₦1,000. */
        @NotNull
        @DecimalMin(value = "1000.00", message = "Mandate amount must be at least ₦1,000")
        BigDecimal mandateAmount,

        /** Human-readable label shown on the mandate notice. */
        @Size(max = 255)
        String description
) {
}
