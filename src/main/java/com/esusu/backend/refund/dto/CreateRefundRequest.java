package com.esusu.backend.refund.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Body of {@code POST /api/v1/groups/{gid}/refunds}. The admin supplies
 * the Contribution to refund and (optionally) a partial amount + a
 * destination bank account. If destination is omitted, Monnify sends
 * the money back to the payer's originating account.
 *
 * <p>Monnify's own limits are enforced at the DTO level so a bad
 * request is caught before we serialize:
 *  - {@code reason} max 64
 *  - {@code customerNote} max 16
 */
public record CreateRefundRequest(

        @NotNull
        UUID contributionId,

        /**
         * Optional. Omit to refund the full contribution amount.
         * Monnify supports partial refunds so a caller can refund
         * less than the original.
         */
        @DecimalMin(value = "50.00", message = "Refund amount must be at least ₦50")
        BigDecimal amount,

        @Size(max = 64)
        String reason,

        @Size(max = 16, message = "Customer note is capped at 16 characters by Monnify")
        String customerNote,

        /** Optional 10-digit NUBAN. If omitted, refunds to the payer's original account. */
        @Pattern(regexp = "^$|^\\d{10}$", message = "Account number must be 10 digits")
        String destinationAccountNumber,

        String destinationAccountBankCode
) {
}
