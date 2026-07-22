package com.esusu.backend.invoice;

import com.esusu.backend.invoice.dto.CreateInvoiceRequest;
import com.esusu.backend.invoice.dto.InvoiceResponse;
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
 * REST surface for invoices. Layered onto the existing group /
 * per-user URL conventions.
 *
 * <ul>
 *   <li>{@code POST /api/v1/groups/{groupId}/invoices} — admin creates one</li>
 *   <li>{@code GET  /api/v1/groups/{groupId}/invoices} — admin lists all in a group</li>
 *   <li>{@code GET  /api/v1/users/me/invoices} — recipient view</li>
 *   <li>{@code GET  /api/v1/invoices/{id}}</li>
 *   <li>{@code POST /api/v1/invoices/{id}/cancel}</li>
 * </ul>
 *
 * <p>Issuing an invoice moves money from a specific member's bank/card
 * to the group's collection wallet — we treat that as sensitive
 * enough to require KYC_TIER_2, mirroring payouts and group-wallet
 * bill payments.
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class InvoiceController {

    private final InvoiceService invoices;

    public InvoiceController(InvoiceService invoices) {
        this.invoices = invoices;
    }

    @PostMapping("/groups/{groupId}/invoices")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public ResponseEntity<InvoiceResponse> create(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @Valid @RequestBody CreateInvoiceRequest req) {
        InvoiceResponse resp = invoices.create(caller, groupId, req);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @GetMapping("/groups/{groupId}/invoices")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<InvoiceResponse> listByGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return invoices.listByGroup(caller, groupId, pageable);
    }

    @GetMapping("/users/me/invoices")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<InvoiceResponse> listMineAsRecipient(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return invoices.listMineAsRecipient(caller, pageable);
    }

    @GetMapping("/invoices/{invoiceId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public InvoiceResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID invoiceId) {
        return invoices.getById(caller, invoiceId);
    }

    @PostMapping("/invoices/{invoiceId}/cancel")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public InvoiceResponse cancel(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID invoiceId) {
        return invoices.cancel(caller, invoiceId);
    }
}
