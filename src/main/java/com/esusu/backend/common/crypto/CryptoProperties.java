package com.esusu.backend.common.crypto;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "esusu.crypto")
@Validated
public record CryptoProperties(
        @NotBlank String key
) {
}
