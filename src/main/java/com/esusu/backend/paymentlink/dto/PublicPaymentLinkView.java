package com.esusu.backend.paymentlink.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The subset of a payment link that's safe to show to an unauthenticated
 * payer on the public {@code /pay/{slug}} page. Deliberately omits
 * everything internal (owner user id, our internal UUID, ledger counts).
 */
public record PublicPaymentLinkView(
        String publicSlug,
        String groupName,
        /** Nullable — payer-chooses if absent. */
        BigDecimal amount,
        String description,
        Instant expiryDate,
        boolean active
) {
}
