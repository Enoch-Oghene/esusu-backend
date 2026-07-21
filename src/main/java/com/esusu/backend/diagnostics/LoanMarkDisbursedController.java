package com.esusu.backend.diagnostics;

import com.esusu.backend.loan.LoanService;
import com.esusu.backend.loan.dto.LoanResponse;
import com.esusu.backend.security.AuthenticatedUser;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/diagnostics/loans")
@Profile("sandbox")
public class LoanMarkDisbursedController {

    private static final Logger log = LoggerFactory.getLogger(LoanMarkDisbursedController.class);

    private final LoanService loans;

    public LoanMarkDisbursedController(LoanService loans) {
        this.loans = loans;
    }

    @PostMapping("/{loanId}/mark-disbursed")
    public LoanResponse markDisbursed(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID loanId) {
        log.warn("SANDBOX_BYPASS loan_mark_disbursed loanId={} caller={} - never use in live",
                loanId, caller.userId());
        return loans.markDisbursed(loanId);
    }
}
