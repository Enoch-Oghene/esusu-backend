package com.esusu.backend.bill;

import com.esusu.backend.bill.dto.BillPaymentResponse;
import com.esusu.backend.security.AuthenticatedUser;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Scoped read endpoints for Bill Payments. Kept in a separate controller
 * so the primary {@link BillPaymentController} can stay mounted under
 * {@code /api/v1/bills} while these follow the existing user-scoped /
 * group-scoped convention ({@code /api/v1/users/me/bills} and
 * {@code /api/v1/groups/&#123;id&#125;/bills}) mirroring how contributions,
 * loans, etc. expose their lists.
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class BillPaymentListController {

    private final BillPaymentService bills;

    public BillPaymentListController(BillPaymentService bills) {
        this.bills = bills;
    }

    @GetMapping("/users/me/bills")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<BillPaymentResponse> listMine(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return bills.listMine(caller, pageable);
    }

    @GetMapping("/groups/{groupId}/bills")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<BillPaymentResponse> listByGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return bills.listByGroup(caller, groupId, pageable);
    }
}
