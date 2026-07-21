package com.esusu.backend.user;

import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.dto.ReservedAccountResponse;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Group-scoped reserved account endpoints.
 *
 * <p>The controller is mounted under {@code /api/v1/groups/{groupId}}
 * rather than a top-level {@code /api/v1/reserved-accounts} to match the
 * ownership hierarchy — a reserved account belongs to a group, not to
 * itself. GET is available to any ACTIVE member; POST is creator-only
 * (enforced in service).
 */
@RestController
@RequestMapping("/api/v1/groups/{groupId}/reserved-account")
@Profile("!test")
public class ReservedAccountController {

    private final ReservedAccountService accounts;

    public ReservedAccountController(ReservedAccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public ResponseEntity<ReservedAccountResponse> ensure(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId) {
        ReservedAccountResponse resp = accounts.ensureForGroup(caller, groupId);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ReservedAccountResponse get(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId) {
        return accounts.getForGroup(caller, groupId);
    }
}
