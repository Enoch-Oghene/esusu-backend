package com.esusu.backend.payout;

import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled payout discovery job.
 *
 * <p>Runs every 60 seconds looking for SCHEDULED payouts whose
 * {@code scheduled_date} has arrived. For Phase 6 this job just LOGS
 * what it finds — real execution against Monnify's Disbursement API
 * lands in Phase 7 once sandbox wallet funding is wired.
 *
 * <p>Shipping the mechanism now (instead of "when we need it") proves
 * the {@code @EnableScheduling} wiring works and gives us a natural
 * hook point for later, without disrupting the smoke test.
 *
 * <p>Profile-excluded from {@code test} because the entire payout stack
 * (including the {@link PayoutRepository}) is DB-backed.
 */
@Component
@Profile("!test")
public class PayoutScheduler {

    private static final Logger log = LoggerFactory.getLogger(PayoutScheduler.class);

    private final PayoutRepository payouts;

    public PayoutScheduler(PayoutRepository payouts) {
        this.payouts = payouts;
    }

    @Scheduled(fixedDelayString = "PT60S", initialDelayString = "PT30S")
    public void discoverDuePayouts() {
        LocalDate today = LocalDate.now();
        List<Payout> due = payouts.findByStatusAndScheduledDateLessThanEqual(
                PayoutStatus.SCHEDULED, today);
        if (due.isEmpty()) {
            log.debug("Payout discovery: no SCHEDULED payouts due on or before {}", today);
            return;
        }
        // Deliberately just log for Phase 6. Real execution wired later.
        log.info("Payout discovery: {} SCHEDULED payouts due on or before {} - execution deferred to Phase 7",
                due.size(), today);
    }
}
