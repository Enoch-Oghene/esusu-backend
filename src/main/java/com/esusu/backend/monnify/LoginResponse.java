package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LoginResponse(
        boolean requestSuccessful,
        String responseMessage,
        String responseCode,
        LoginBody responseBody
) {
}
