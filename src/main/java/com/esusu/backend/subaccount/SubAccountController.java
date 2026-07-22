package com.esusu.backend.subaccount;

import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.subaccount.dto.CreateSubAccountRequest;
import com.esusu.backend.subaccount.dto.SubAccountResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sub-account endpoints. Group-scoped operations require TIER_2 (they
 * change how future group payments are split); user-scoped ones need
 * TIER_1 (member registering their own beneficiary account).
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class SubAccountController {

    private final SubAccountService subAccounts;

    public SubAccountController(SubAccountService subAccounts) {
        this.subAccounts = subAccounts;
    }

    // ---- Group-scoped ----

    @PostMapping("/groups/{groupId}/sub-accounts")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<SubAccountResponse> createForGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @Valid @RequestBody CreateSubAccountRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                subAccounts.createForGroup(caller, groupId, req));
    }

    @GetMapping("/groups/{groupId}/sub-accounts")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public List<SubAccountResponse> listForGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId) {
        return subAccounts.listForGroup(caller, groupId);
    }

    // ---- User-scoped ----

    @PostMapping("/users/me/sub-accounts")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<SubAccountResponse> createForMe(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody CreateSubAccountRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                subAccounts.createForMe(caller, req));
    }

    @GetMapping("/users/me/sub-accounts")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public List<SubAccountResponse> listForMe(
            @AuthenticationPrincipal AuthenticatedUser caller) {
        return subAccounts.listForMe(caller);
    }

    // ---- Delete ----

    @DeleteMapping("/sub-accounts/{subAccountId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID subAccountId) {
        subAccounts.delete(caller, subAccountId);
        return ResponseEntity.noContent().build();
    }
}
