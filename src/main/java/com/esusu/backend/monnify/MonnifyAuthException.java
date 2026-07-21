package com.esusu.backend.monnify;

public class MonnifyAuthException extends RuntimeException {

    public MonnifyAuthException(String message) {
        super(message);
    }

    public MonnifyAuthException(String message, Throwable cause) {
        super(message, cause);
    }
}
