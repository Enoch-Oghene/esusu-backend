package com.esusu.backend.security;

import com.esusu.backend.user.KycTier;
import com.esusu.backend.user.Role;
import java.util.UUID;

/**
 * The principal object stored in Spring Security's context after a
 * successful JWT validation. Deliberately minimal — just the fields
 * services actually read from the current request.
 *
 * <p>{@code kycTier} and {@code role} snapshot the state at token-issue
 * time. Sensitive operations that mutate either (e.g. NIN verification
 * unlocking loans, admin promotion) issue fresh tokens as part of the
 * flow, so subsequent requests carry the new value without needing a
 * token exchange.
 */
public record AuthenticatedUser(
        UUID userId,
        String phone,
        KycTier kycTier,
        Role role
) {
}
