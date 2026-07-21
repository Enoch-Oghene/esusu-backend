package com.esusu.backend.kyc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record NinVerifyRequest(
        @NotBlank @Pattern(regexp = "^[0-9]{11}$", message = "nin must be 11 digits")
        String nin
) {
}
