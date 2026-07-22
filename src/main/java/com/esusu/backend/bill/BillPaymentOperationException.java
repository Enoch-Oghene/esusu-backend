package com.esusu.backend.bill;

public class BillPaymentOperationException extends RuntimeException {
    public BillPaymentOperationException(String message) {
        super(message);
    }

    public BillPaymentOperationException(String message, Throwable cause) {
        super(message, cause);
    }
}
