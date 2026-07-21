package com.esusu.backend.auth.dto;

import com.esusu.backend.user.KycTier;
import java.time.Instant;
import java.util.UUID;


public record AuthResponse(
        String accessToken,
        Instant accessTokenExpiresAt,
        String refreshToken,
        Instant refreshTokenExpiresAt,
        UserSummary user
) {

    public record UserSummary(
            UUID id,
            String phone,
            KycTier kycTier,
            boolean verified
    ) {
    }
}
