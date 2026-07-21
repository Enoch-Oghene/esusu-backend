package com.esusu.backend.monnify;

public class MonnifyApiException extends RuntimeException {

    private final int status;
    private final String responseBody;

    public MonnifyApiException(String message, int status, String responseBody) {
        super(message);
        this.status = status;
        this.responseBody = responseBody;
    }

    public MonnifyApiException(String message, int status, String responseBody, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.responseBody = responseBody;
    }

    public int getStatus() {
        return status;
    }

    public String getResponseBody() {
        return responseBody;
    }
}
