package com.esusu.backend.refund;

public class RefundOperationException extends RuntimeException {
    public RefundOperationException(String message) { super(message); }
    public RefundOperationException(String message, Throwable cause) { super(message, cause); }
}
