package com.esusu.backend.bulkpayout;

public class BulkPayoutOperationException extends RuntimeException {
    public BulkPayoutOperationException(String message) { super(message); }
    public BulkPayoutOperationException(String message, Throwable cause) { super(message, cause); }
}
