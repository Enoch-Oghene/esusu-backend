package com.esusu.backend.refund;

import com.esusu.backend.refund.dto.CreateRefundRequest;
import com.esusu.backend.refund.dto.RefundResponse;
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
 * Refund endpoints — group admin surface. Creating and refreshing
 * refunds moves real money out of the group wallet, so we require
 * {@code KYC_TIER_2} on those paths. Read endpoints require only
 * {@code TIER_0} with service-layer creator/initiator gating.
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class RefundController {

    private final RefundService refunds;

    public RefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    @PostMapping("/groups/{groupId}/refunds")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public ResponseEntity<RefundResponse> initiate(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @Valid @RequestBody CreateRefundRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                refunds.initiate(caller, groupId, req));
    }

    @GetMapping("/groups/{groupId}/refunds")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<RefundResponse> listByGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return refunds.listByGroup(caller, groupId, pageable);
    }

    @GetMapping("/refunds/{refundId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public RefundResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID refundId) {
        return refunds.getById(caller, refundId);
    }

    @PostMapping("/refunds/{refundId}/refresh")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public RefundResponse refresh(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID refundId) {
        return refunds.refreshStatus(caller, refundId);
    }
}
