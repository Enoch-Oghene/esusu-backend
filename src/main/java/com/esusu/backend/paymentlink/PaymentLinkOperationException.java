package com.esusu.backend.paymentlink;

public class PaymentLinkOperationException extends RuntimeException {
    public PaymentLinkOperationException(String message) {
        super(message);
    }
    public PaymentLinkOperationException(String message, Throwable cause) {
        super(message, cause);
    }
}
