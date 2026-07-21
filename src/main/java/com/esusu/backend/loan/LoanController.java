package com.esusu.backend.loan;

import com.esusu.backend.loan.dto.LoanRepaymentRequestBody;
import com.esusu.backend.loan.dto.LoanRequestBody;
import com.esusu.backend.loan.dto.LoanResponse;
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

@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class LoanController {

    private final LoanService loans;

    public LoanController(LoanService loans) {
        this.loans = loans;
    }

    @PostMapping("/groups/{groupId}/loans")
    @PreAuthorize("hasAuthority('KYC_TIER_1')")
    public ResponseEntity<LoanResponse> request(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @Valid @RequestBody LoanRequestBody body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(loans.request(caller, groupId, body));
    }

    @GetMapping("/loans/{loanId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public LoanResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID loanId) {
        return loans.getById(caller, loanId);
    }

    @GetMapping("/groups/{groupId}/loans")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<LoanResponse> listByGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return loans.listByGroup(caller, groupId, pageable);
    }

    @GetMapping("/users/me/loans")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<LoanResponse> listMine(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return loans.listMine(caller, pageable);
    }

    @PostMapping("/loans/{loanId}/approve")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public LoanResponse approve(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID loanId) {
        return loans.approve(caller, loanId);
    }

    @PostMapping("/loans/{loanId}/reject")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public LoanResponse reject(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID loanId) {
        return loans.reject(caller, loanId);
    }

    @PostMapping("/loans/{loanId}/disburse")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public LoanResponse disburse(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID loanId) {
        return loans.disburse(caller, loanId);
    }

    @PostMapping("/loans/{loanId}/repayments")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public LoanResponse recordRepayment(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID loanId,
            @Valid @RequestBody LoanRepaymentRequestBody body) {
        return loans.recordRepayment(caller, loanId, body);
    }
}
