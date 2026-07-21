package com.esusu.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;


public record SignupRequest(
        @NotBlank
        @Pattern(regexp = "^\\+?[0-9]{10,15}$",
                 message = "phone must be 10–15 digits, optionally prefixed with +")
        String phone,

        @NotBlank
        @Size(min = 8, max = 128, message = "password must be 8–128 characters")
        String password
) {
}
