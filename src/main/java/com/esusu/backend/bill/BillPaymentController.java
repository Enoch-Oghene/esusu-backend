package com.esusu.backend.bill;

import com.esusu.backend.bill.dto.BillPaymentResponse;
import com.esusu.backend.bill.dto.ValidateBillRequest;
import com.esusu.backend.monnify.MonnifyBillsClient;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bills Payment REST surface. Discovery endpoints (categories / billers /
 * products) are open to any authenticated user — the catalog is not
 * sensitive. The vend endpoint requires KYC_TIER_1 for personal-wallet
 * bills and KYC_TIER_2 for group-wallet bills; the service enforces
 * the group-wallet role check (must be creator) on top.
 */
@RestController
@RequestMapping("/api/v1/bills")
@Profile("!test")
public class BillPaymentController {

    private final BillPaymentService bills;

    public BillPaymentController(BillPaymentService bills) {
        this.bills = bills;
    }

    // ------------------------------------------------------------------
    // Discovery
    // ------------------------------------------------------------------

    @GetMapping("/categories")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MonnifyBillsClient.CategoriesEnvelope categories() {
        return bills.listCategories();
    }

    @GetMapping("/billers")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MonnifyBillsClient.BillersEnvelope billers(
            @RequestParam(value = "categoryCode", required = false) String categoryCode) {
        return bills.listBillers(categoryCode);
    }

    @GetMapping("/products")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MonnifyBillsClient.ProductsEnvelope products(
            @RequestParam("billerCode") String billerCode) {
        return bills.listProducts(billerCode);
    }

    // ------------------------------------------------------------------
    // Wizard steps
    // ------------------------------------------------------------------

    /**
     * Kicks off the wizard — creates a BillPayment row and validates
     * the customer identifier. Personal bills need KYC_TIER_1;
     * group-wallet bills need KYC_TIER_2 (same gate as payouts).
     * The service enforces the finer group-creator role check.
     */
    @PostMapping("/validate")
    @PreAuthorize("hasAuthority('KYC_TIER_1')")
    public ResponseEntity<BillPaymentResponse> validate(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody ValidateBillRequest req) {
        BillPaymentResponse resp = bills.initiateAndValidate(caller, req);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    /** Confirms the vend — debits wallet, calls Monnify, transitions to COMPLETED. */
    @PostMapping("/{billId}/vend")
    @PreAuthorize("hasAuthority('KYC_TIER_1')")
    public BillPaymentResponse vend(@AuthenticationPrincipal AuthenticatedUser caller,
                                    @PathVariable UUID billId) {
        return bills.vend(caller, billId);
    }

    @PostMapping("/{billId}/requery")
    @PreAuthorize("hasAuthority('KYC_TIER_1')")
    public BillPaymentResponse requery(@AuthenticationPrincipal AuthenticatedUser caller,
                                       @PathVariable UUID billId) {
        return bills.requery(caller, billId);
    }

    // ------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------

    @GetMapping("/{billId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public BillPaymentResponse getById(@AuthenticationPrincipal AuthenticatedUser caller,
                                       @PathVariable UUID billId) {
        return bills.getById(caller, billId);
    }
}
