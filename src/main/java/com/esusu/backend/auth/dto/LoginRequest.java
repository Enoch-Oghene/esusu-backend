package com.esusu.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;


public record LoginRequest(
        @NotBlank
        @Pattern(regexp = "^\\+?[0-9]{10,15}$")
        String phone,

        @NotBlank
        String password,

        @Size(max = 255)
        String deviceId
) {
}
