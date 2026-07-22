package com.esusu.backend.paymentlink;

import com.esusu.backend.paymentlink.dto.CreatePaymentLinkRequest;
import com.esusu.backend.paymentlink.dto.PaymentLinkResponse;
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
 * Admin endpoints for group pay-links — creator-only surface. The
 * public payer surface lives on {@link PublicPaymentLinkController} so
 * security config can cleanly split the auth model.
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class PaymentLinkController {

    private final PaymentLinkService links;

    public PaymentLinkController(PaymentLinkService links) {
        this.links = links;
    }

    @PostMapping("/groups/{groupId}/payment-links")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public ResponseEntity<PaymentLinkResponse> create(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @Valid @RequestBody CreatePaymentLinkRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                links.create(caller, groupId, req));
    }

    @GetMapping("/groups/{groupId}/payment-links")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<PaymentLinkResponse> listByGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return links.listByGroup(caller, groupId, pageable);
    }

    @PostMapping("/payment-links/{linkId}/deactivate")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public PaymentLinkResponse deactivate(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID linkId) {
        return links.deactivate(caller, linkId);
    }
}
