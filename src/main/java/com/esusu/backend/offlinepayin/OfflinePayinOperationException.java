package com.esusu.backend.offlinepayin;

public class OfflinePayinOperationException extends RuntimeException {
    public OfflinePayinOperationException(String message) { super(message); }
    public OfflinePayinOperationException(String message, Throwable cause) { super(message, cause); }
}
