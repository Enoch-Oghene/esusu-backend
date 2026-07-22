package com.esusu.backend.offlinepayin.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Body for {@code POST /api/v1/offline-payin/tokens} — the member (or
 * group admin, if group-scoped) asks for a cash-payment token they
 * can take to any Moniepoint agent.
 */
public record IssueOfflinePayinTokenRequest(

        /** Nullable — omit for a general top-up token (no group context). */
        UUID groupId,

        /**
         * Nullable — required when the Monnify Offline Product is
         * Fixed type; omit for Variable product tokens (payer chooses
         * amount at the agent).
         */
        @DecimalMin(value = "50.00", message = "Amount must be at least ₦50")
        BigDecimal amount,

        /** Nullable — no expiry if omitted. */
        @Future
        Instant expiryDate,

        /**
         * Optional custom description. Falls back to the member's name
         * plus (if given) the group name.
         */
        @Size(max = 200)
        String description,

        /**
         * Whether the same token can be presented multiple times. Only
         * makes sense for Variable-product tokens; Fixed-product tokens
         * are always single-use once consumed.
         */
        boolean reusable
) {
}
