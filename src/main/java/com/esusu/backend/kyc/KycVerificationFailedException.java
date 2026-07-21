package com.esusu.backend.kyc;


public class KycVerificationFailedException extends RuntimeException {

    public KycVerificationFailedException(String message) {
        super(message);
    }
}
