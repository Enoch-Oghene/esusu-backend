package com.esusu.backend.mandate;

import com.esusu.backend.mandate.dto.CreateMandateRequest;
import com.esusu.backend.mandate.dto.DebitMandateRequest;
import com.esusu.backend.mandate.dto.DirectDebitMandateResponse;
import com.esusu.backend.mandate.dto.MandateDebitResponse;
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
 * REST surface for Direct Debit mandates. Requires KYC_TIER_1 to
 * create / debit / cancel — the mandate points at a real bank
 * account and Nigerian regulation demands the account holder be
 * KYC-verified. Read endpoints are open at TIER_0.
 */
@RestController
@RequestMapping("/api/v1/mandates")
@Profile("!test")
public class DirectDebitMandateController {

    private final DirectDebitMandateService mandates;

    public DirectDebitMandateController(DirectDebitMandateService mandates) {
        this.mandates = mandates;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<DirectDebitMandateResponse> create(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody CreateMandateRequest req) {
        DirectDebitMandateResponse resp = mandates.create(caller, req);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<DirectDebitMandateResponse> listMine(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return mandates.listMine(caller, pageable);
    }

    @GetMapping("/{mandateId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public DirectDebitMandateResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID mandateId) {
        return mandates.getById(caller, mandateId);
    }

    /** Polls Monnify for the current mandate status. Used after auth-link click. */
    @PostMapping("/{mandateId}/refresh")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public DirectDebitMandateResponse refresh(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID mandateId) {
        return mandates.refreshStatus(caller, mandateId);
    }

    @PostMapping("/{mandateId}/debit")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MandateDebitResponse debit(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID mandateId,
            @Valid @RequestBody DebitMandateRequest req) {
        return mandates.debit(caller, mandateId, req);
    }

    @PostMapping("/{mandateId}/cancel")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public DirectDebitMandateResponse cancel(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID mandateId) {
        return mandates.cancel(caller, mandateId);
    }
}
