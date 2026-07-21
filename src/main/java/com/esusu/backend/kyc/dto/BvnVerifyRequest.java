package com.esusu.backend.kyc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;


public record BvnVerifyRequest(
        @NotBlank @Pattern(regexp = "^[0-9]{11}$", message = "bvn must be 11 digits")
        String bvn,

        @NotBlank @Pattern(regexp = "^[0-9]{10}$", message = "accountNumber must be 10 digits")
        String accountNumber,

        @NotBlank @Pattern(regexp = "^[0-9]{3,6}$", message = "bankCode must be 3–6 digits")
        String bankCode
) {
}
