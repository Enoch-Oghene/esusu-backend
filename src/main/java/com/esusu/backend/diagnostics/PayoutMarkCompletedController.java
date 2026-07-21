package com.esusu.backend.diagnostics;

import com.esusu.backend.payout.PayoutService;
import com.esusu.backend.payout.dto.PayoutResponse;
import com.esusu.backend.security.AuthenticatedUser;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/diagnostics/payouts")
@Profile("sandbox")
public class PayoutMarkCompletedController {

    private static final Logger log = LoggerFactory.getLogger(PayoutMarkCompletedController.class);

    private final PayoutService payouts;

    public PayoutMarkCompletedController(PayoutService payouts) {
        this.payouts = payouts;
    }

    @PostMapping("/{payoutId}/mark-completed")
    public PayoutResponse markCompleted(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID payoutId) {
        log.warn("SANDBOX_BYPASS payout_mark_completed payoutId={} caller={} - never use in live",
                payoutId, caller.userId());
        return payouts.markCompleted(payoutId);
    }
}
