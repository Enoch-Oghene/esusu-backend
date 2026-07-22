package com.esusu.backend.offlinepayin;

import com.esusu.backend.offlinepayin.dto.IssueOfflinePayinTokenRequest;
import com.esusu.backend.offlinepayin.dto.OfflinePaymentTokenResponse;
import com.esusu.backend.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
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
 * Member-facing endpoints for cash-payment tokens. Members generate a
 * token, show it (with the merchant's Monnify product code) to any
 * Moniepoint agent, pay cash. Monnify calls our public payer-verify
 * endpoint (see {@code PayerVerificationController}) synchronously and
 * then sends a {@code SUCCESSFUL_TRANSACTION} webhook once cash is
 * collected.
 */
@RestController
@RequestMapping("/api/v1/offline-payin/tokens")
@Profile("!test")
public class OfflinePayinController {

    private final OfflinePayinService service;

    public OfflinePayinController(OfflinePayinService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('KYC_TIER_1')")
    public ResponseEntity<OfflinePaymentTokenResponse> issue(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody IssueOfflinePayinTokenRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.issue(caller, req));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public List<OfflinePaymentTokenResponse> listMine(
            @AuthenticationPrincipal AuthenticatedUser caller) {
        return service.listMine(caller);
    }

    @GetMapping("/{tokenId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public OfflinePaymentTokenResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID tokenId) {
        return service.getById(caller, tokenId);
    }

    @PostMapping("/{tokenId}/cancel")
    @PreAuthorize("hasAuthority('KYC_TIER_1')")
    public OfflinePaymentTokenResponse cancel(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID tokenId) {
        return service.cancel(caller, tokenId);
    }
}
