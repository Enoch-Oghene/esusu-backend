package com.esusu.backend.auth;

public class DeviceVerificationRequiredException extends RuntimeException {
    public DeviceVerificationRequiredException(String message) {
        super(message);
    }
}
