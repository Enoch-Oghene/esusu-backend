package com.esusu.backend.auth.jwt;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;


@ConfigurationProperties(prefix = "esusu.jwt")
@Validated
public record JwtProperties(

        /** HMAC-SHA256 signing secret. Must be >= 32 chars. */
        @NotBlank String secret,

        /** Access token lifetime in seconds. Default 15 minutes. */
        @Min(60) long accessTtlSeconds,

        /** Refresh token lifetime in seconds. Default 30 days. */
        @Min(3600) long refreshTtlSeconds,

        /** {@code iss} claim on every issued token. Also validated on parse. */
        @NotBlank String issuer
) {
}
