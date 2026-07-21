package com.esusu.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;


public record VerifyDeviceRequest(
        @NotBlank
        @Pattern(regexp = "^\\+?[0-9]{10,15}$")
        String phone,

        @NotBlank
        @Size(min = 4, max = 10)
        String otp,

        @NotBlank
        @Size(max = 255)
        String deviceId
) {
}
