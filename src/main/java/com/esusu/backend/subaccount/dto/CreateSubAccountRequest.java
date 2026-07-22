package com.esusu.backend.subaccount.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Body for {@code POST /api/v1/groups/{gid}/sub-accounts} (or the
 * user-scoped equivalent). The caller supplies bank details for the
 * destination account and an optional default split percentage.
 */
public record CreateSubAccountRequest(

        @Size(max = 100)
        String label,

        @NotBlank
        @Size(min = 3, max = 16)
        String bankCode,

        @NotBlank
        @Pattern(regexp = "\\d{10}", message = "Account number must be 10 digits")
        String accountNumber,

        @NotBlank
        @Email
        String email,

        @DecimalMin(value = "0.00", message = "Split percentage cannot be negative")
        @DecimalMax(value = "100.00", message = "Split percentage cannot exceed 100")
        BigDecimal defaultSplitPercentage
) {
}
