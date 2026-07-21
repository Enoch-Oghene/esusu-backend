package com.esusu.backend.payout;

import com.esusu.backend.payout.dto.PayoutResponse;
import com.esusu.backend.security.AuthenticatedUser;
import java.util.List;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for the payout lifecycle (spec §6).
 *
 * <ul>
 *   <li>{@code POST /api/v1/groups/{groupId}/payouts/generate} — creator only,
 *       produces the schedule (SCHEDULED rows for every ACTIVE member with a slot)</li>
 *   <li>{@code GET /api/v1/groups/{groupId}/payouts} — group payout history (members)</li>
 *   <li>{@code POST /api/v1/payouts/{id}/execute} — creator triggers real Monnify
 *       execution (Phase 6 stubs the Monnify call; real disbursement wired in Phase 7)</li>
 *   <li>{@code GET /api/v1/payouts/{id}} — single payout, visible to recipient +
 *       group creator + active members</li>
 *   <li>{@code GET /api/v1/users/me/payouts} — my payouts across all groups</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class PayoutController {

    private final PayoutService payouts;

    public PayoutController(PayoutService payouts) {
        this.payouts = payouts;
    }

    @PostMapping("/groups/{groupId}/payouts/generate")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public ResponseEntity<List<PayoutResponse>> generate(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId) {
        List<PayoutResponse> resp = payouts.generateSchedule(caller, groupId);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @GetMapping("/groups/{groupId}/payouts")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<PayoutResponse> listByGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PageableDefault(size = 20, sort = "scheduledDate") Pageable pageable) {
        return payouts.listByGroup(caller, groupId, pageable);
    }

    @GetMapping("/payouts/{payoutId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public PayoutResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID payoutId) {
        return payouts.getById(caller, payoutId);
    }

    @PostMapping("/payouts/{payoutId}/execute")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public PayoutResponse execute(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID payoutId) {
        return payouts.execute(caller, payoutId);
    }

    @GetMapping("/users/me/payouts")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<PayoutResponse> listMine(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PageableDefault(size = 20, sort = "scheduledDate") Pageable pageable) {
        return payouts.listMine(caller, pageable);
    }
}
