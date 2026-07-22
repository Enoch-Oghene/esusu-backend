package com.esusu.backend.savedcard.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Payload returned to the frontend. Deliberately omits the full
 * {@code monnifyCardToken} — the frontend never needs the raw token,
 * it references cards by our internal {@link #id}.
 */
public record SavedCardResponse(
        UUID id,
        UUID userId,
        String last4,
        String cardType,
        String bankName,
        String holderName,
        String expMonth,
        String expYear,
        boolean isDefault,
        Instant createdAt
) {
}
