package com.esusu.backend.mandate;

public class MandateOperationException extends RuntimeException {
    public MandateOperationException(String message) {
        super(message);
    }

    public MandateOperationException(String message, Throwable cause) {
        super(message, cause);
    }
}
