package com.esusu.backend.bulkpayout;

import com.esusu.backend.bulkpayout.dto.BulkPayoutResponse;
import com.esusu.backend.bulkpayout.dto.CreateBulkPayoutRequest;
import com.esusu.backend.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bulk payout endpoints. Money moves out of the group wallet, so
 * initiate + refresh require {@code KYC_TIER_2}. Reads gate at
 * {@code TIER_0} with service-layer creator/initiator checks.
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class BulkPayoutController {

    private final BulkPayoutService bulkPayouts;

    public BulkPayoutController(BulkPayoutService bulkPayouts) {
        this.bulkPayouts = bulkPayouts;
    }

    @PostMapping("/groups/{groupId}/bulk-payouts")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public ResponseEntity<BulkPayoutResponse> initiate(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @Valid @RequestBody CreateBulkPayoutRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                bulkPayouts.initiate(caller, groupId, req));
    }

    @GetMapping("/groups/{groupId}/bulk-payouts")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<BulkPayoutResponse> listByGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return bulkPayouts.listByGroup(caller, groupId, pageable);
    }

    @GetMapping("/bulk-payouts/{bulkPayoutId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public BulkPayoutResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID bulkPayoutId) {
        return bulkPayouts.getById(caller, bulkPayoutId);
    }

    @PostMapping("/bulk-payouts/{bulkPayoutId}/refresh")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public BulkPayoutResponse refresh(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID bulkPayoutId) {
        return bulkPayouts.refreshStatus(caller, bulkPayoutId);
    }
}
