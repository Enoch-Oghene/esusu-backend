package com.esusu.backend.auth.dto;


public record SignupResponse(
        String phone,
        boolean otpSent,
        String message
) {
}
