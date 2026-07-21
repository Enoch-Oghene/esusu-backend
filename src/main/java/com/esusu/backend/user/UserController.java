package com.esusu.backend.user;

import com.esusu.backend.security.AuthenticatedUser;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

/**
 * Read endpoints for the authenticated user's own profile. Requires
 * a valid access token (any KYC tier).
 *
 * <p>Profile-excluded from {@code test} — depends on the JPA
 * {@link UserRepository}, which the context-loads test skips.
 */
@RestController
@RequestMapping("/api/v1/users")
@Profile("!test")
public class UserController {

    private final UserRepository users;

    public UserController(UserRepository users) {
        this.users = users;
    }

    /**
     * "Who am I?" — used by clients on app launch to hydrate state from
     * the current access token, and by our Phase 3 smoke test to prove
     * a protected endpoint works end-to-end.
     */
    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal AuthenticatedUser principal) {
        User u = users.findById(principal.userId())
                .orElseThrow(() -> new IllegalStateException(
                        "Authenticated user id " + principal.userId() + " has no matching DB row"));
        return new MeResponse(
                u.getId(),
                u.getPhone(),
                u.getEmail(),
                u.getKycTier(),
                u.isVerified(),
                u.getStatus(),
                u.getTrustScore()
        );
    }

    public record MeResponse(
            UUID id,
            String phone,
            String email,
            KycTier kycTier,
            boolean verified,
            UserStatus status,
            int trustScore
    ) {
    }
}
