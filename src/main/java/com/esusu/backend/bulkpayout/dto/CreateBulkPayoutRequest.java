package com.esusu.backend.bulkpayout.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Request body for {@code POST /api/v1/groups/{gid}/bulk-payouts}. The
 * admin supplies the batch title + narration + list of recipient rows.
 * Sum of item amounts must be ≤ current group wallet balance —
 * enforced service-side; here we only enforce per-row minimums so a
 * bad row is caught before serialization.
 */
public record CreateBulkPayoutRequest(

        @NotBlank
        @Size(max = 100)
        String title,

        @Size(max = 255)
        String narration,

        @NotEmpty(message = "At least one recipient row is required")
        @Size(max = 500, message = "Batch too large — Monnify caps bulk transfers, keep under 500 rows")
        @Valid
        List<Item> items
) {

    public record Item(

            /** Optional link back to a User row. Doesn't affect the wire — just book-keeping. */
            UUID recipientUserId,

            @NotNull
            @DecimalMin(value = "50.00", message = "Amount must be at least ₦50")
            BigDecimal amount,

            @Size(max = 100)
            String narration,

            @NotBlank
            @Pattern(regexp = "\\d{10}", message = "Account number must be 10 digits")
            String destinationAccountNumber,

            @NotBlank
            @Size(min = 3, max = 16)
            String destinationBankCode
    ) {
    }
}
