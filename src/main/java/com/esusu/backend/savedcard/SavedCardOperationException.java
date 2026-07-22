package com.esusu.backend.savedcard;

public class SavedCardOperationException extends RuntimeException {
    public SavedCardOperationException(String message) { super(message); }
    public SavedCardOperationException(String message, Throwable cause) { super(message, cause); }
}
