package com.esusu.backend.reconciliation;

import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly reconciliation trigger (spec §12): 03:00 server time every day.
 *
 * <p>Scans the previous 24 hours' contributions, payouts, and loans.
 * That window is a compromise: long enough to survive a missed run
 * (yesterday's + today's overlap harmlessly since findings are idempotent
 * per (run, entity) — a second finding on the same entity from a second
 * run just adds a fresh row for the operator to see), short enough to
 * keep a single run bounded.
 *
 * <p>Profile-scoped to sandbox / live because the job depends on Monnify
 * clients that don't exist in {@code test} / {@code local}.
 */
@Component
@Profile({"sandbox", "live"})
public class ReconciliationScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationScheduler.class);

    private static final Duration WINDOW = Duration.ofHours(24);

    private final ReconciliationService service;

    public ReconciliationScheduler(ReconciliationService service) {
        this.service = service;
    }

    /**
     * Cron "second minute hour day-of-month month day-of-week" — 03:00
     * every day. Adjusts for the JVM's local time zone; if this needs
     * to be UTC, the deployment fixes it via {@code -Duser.timezone=UTC}
     * (the existing convention across the codebase — see
     * {@code application.yml} Hibernate jdbc.time_zone).
     */
    @Scheduled(cron = "0 0 3 * * *")
    public void runNightlyReconciliation() {
        Instant end = Instant.now();
        Instant start = end.minus(WINDOW);
        log.info("Nightly reconciliation triggered for window [{} .. {})", start, end);
        try {
            service.runReconciliation(start, end);
        } catch (RuntimeException e) {
            // ReconciliationService already logs + persists a FAILED
            // run on internal errors; this catch handles the outer
            // "couldn't even start" case.
            log.error("Nightly reconciliation failed catastrophically", e);
        }
    }
}
