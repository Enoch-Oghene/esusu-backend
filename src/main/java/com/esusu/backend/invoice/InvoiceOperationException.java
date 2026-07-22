package com.esusu.backend.invoice;

public class InvoiceOperationException extends RuntimeException {
    public InvoiceOperationException(String message) {
        super(message);
    }
    public InvoiceOperationException(String message, Throwable cause) {
        super(message, cause);
    }
}
