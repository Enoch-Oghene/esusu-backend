package com.esusu.backend.kyc.dto;

import com.esusu.backend.user.KycTier;

public record KycVerificationResult(
        boolean verified,
        KycTier newKycTier,
        String message
) {
}
