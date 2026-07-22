package com.esusu.backend.subaccount;

public class SubAccountOperationException extends RuntimeException {
    public SubAccountOperationException(String message) { super(message); }
    public SubAccountOperationException(String message, Throwable cause) { super(message, cause); }
}
