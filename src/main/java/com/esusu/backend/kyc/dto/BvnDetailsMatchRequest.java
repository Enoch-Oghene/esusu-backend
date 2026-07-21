package com.esusu.backend.kyc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;


public record BvnDetailsMatchRequest(
        @NotBlank @Pattern(regexp = "^[0-9]{11}$", message = "bvn must be 11 digits")
        String bvn,

        @NotBlank String firstName,
        @NotBlank String lastName,

        /** Optional but improves match confidence. YYYY-MM-DD. */
        String dateOfBirth
) {
}
