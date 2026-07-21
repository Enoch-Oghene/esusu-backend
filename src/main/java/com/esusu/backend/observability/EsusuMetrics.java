package com.esusu.backend.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Centralised Micrometer counter registry for Esusu business events
 * (Phase 13, spec sec 15).
 *
 * <p>Rather than sprinkling {@code registry.counter("some.name")} calls
 * across a dozen services, every business metric is registered here with
 * a documented name and tag set. Services inject {@code EsusuMetrics}
 * and call the fluent helpers, so:
 *
 * <ul>
 *   <li>The metric catalogue lives in one file that grep can find.</li>
 *   <li>Tag values are constrained — no accidental high-cardinality
 *       explosions from user IDs or free-text values ending up as
 *       Prometheus label values.</li>
 *   <li>MONITORING.md and this class are the two authorities on what
 *       metrics exist; they stay in sync because reviewers see both
 *       change in the same PR.</li>
 * </ul>
 *
 * <p>All names live under the {@code esusu.} prefix. Custom counters
 * appear at {@code /actuator/prometheus} alongside the Boot defaults
 * (JVM memory, HTTP request latency, DB pool, Redis, etc).
 *
 * <p><b>Cardinality budget.</b> Every tag added to a counter multiplies
 * the number of Prometheus time series stored. The tags below are all
 * low-cardinality bounded enums; do not add user IDs, phone numbers, or
 * free-text as tags without checking the label impact.
 */
@Component
public class EsusuMetrics {

    private final MeterRegistry registry;

    public EsusuMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    // ------------------------------------------------------------------
    // Webhook events (Phase 9 / 10 / 11 hot path)
    // ------------------------------------------------------------------

    /**
     * Count of inbound webhook envelopes received, regardless of outcome.
     * Grouped by Monnify eventType. A sudden dip is a Monnify-side
     * incident; a spike is either legitimate traffic or replay.
     */
    public void webhookReceived(String eventType) {
        Counter.builder("esusu.webhook.received")
                .description("Inbound Monnify webhook envelopes received")
                .tag("event_type", sanitize(eventType))
                .register(registry)
                .increment();
    }

    /**
     * Count of webhook envelopes rejected because their HMAC signature
     * did not verify. Any non-zero rate here is a security signal — either
     * Monnify's shared secret rotated without our side updating, or
     * something is spoofing traffic.
     */
    public void webhookSignatureInvalid() {
        Counter.builder("esusu.webhook.signature_invalid")
                .description("Webhook HMAC signature verification failures")
                .register(registry)
                .increment();
    }

    /**
     * Count of webhook rows promoted to DEAD_LETTER after exceeding the
     * Phase 10 retry cap. Any non-zero rate warrants an ops page — these
     * are transactions we couldn't process end-to-end.
     */
    public void webhookDeadLettered(String eventType) {
        Counter.builder("esusu.webhook.dead_letter")
                .description("Webhooks moved to DEAD_LETTER after retry exhaustion")
                .tag("event_type", sanitize(eventType))
                .register(registry)
                .increment();
    }

    // ------------------------------------------------------------------
    // Auth events (Phase 11 hot path)
    // ------------------------------------------------------------------

    /**
     * Count of login attempts by outcome. Outcomes are drawn from a
     * fixed vocabulary (success | invalid_credentials | locked |
     * unverified | device_mismatch) so the tag stays low-cardinality.
     * device_mismatch is expected on legitimate device changes but a
     * concentrated spike could indicate token theft.
     */
    public void loginAttempt(String outcome) {
        Counter.builder("esusu.auth.login_attempt")
                .description("Login attempts by outcome")
                .tag("outcome", sanitize(outcome))
                .register(registry)
                .increment();
    }

    /**
     * Count of per-phone lockouts triggered by the Phase 11 login
     * lockout counter. A spike here + concentrated IPs = brute force
     * campaign.
     */
    public void authLockout() {
        Counter.builder("esusu.auth.lockout")
                .description("Login lockouts triggered (Phase 11 per-phone counter)")
                .register(registry)
                .increment();
    }

    /**
     * Count of transaction PIN failures by reason (HEADER_MISSING |
     * MISMATCH | LOCKED | NOT_SET). Read alongside auth.lockout for a
     * fuller picture of authentication pressure.
     */
    public void pinFailure(String reason) {
        Counter.builder("esusu.security.pin_failure")
                .description("Transaction PIN check failures by reason")
                .tag("reason", sanitize(reason))
                .register(registry)
                .increment();
    }

    /**
     * Count of requests rejected by the Phase 11 Bucket4j rate limiter.
     * Tagged by bucket (auth | webhook). A sustained non-zero rate
     * means either legitimate traffic exceeds the configured cap or
     * an attack is active.
     */
    public void rateLimitRejected(String bucket) {
        Counter.builder("esusu.rate_limit.rejected")
                .description("Requests rejected by Bucket4j rate limiter")
                .tag("bucket", sanitize(bucket))
                .register(registry)
                .increment();
    }

    // ------------------------------------------------------------------
    // Business events (Phase 5 / 7 / 10)
    // ------------------------------------------------------------------

    /**
     * Contribution ingestion by outcome (success | failure). Watched
     * alongside the webhook counter to spot ingestion-side bugs that
     * webhook-side stats alone don't reveal.
     */
    public void contributionProcessed(String outcome) {
        Counter.builder("esusu.contribution.processed")
                .description("Contributions processed by outcome")
                .tag("outcome", sanitize(outcome))
                .register(registry)
                .increment();
    }

    /**
     * Loan request outcomes (approved | rejected). Trend line here
     * tracks trust-score-gated approval rates over time.
     */
    public void loanRequest(String outcome) {
        Counter.builder("esusu.loan.request")
                .description("Loan request outcomes")
                .tag("outcome", sanitize(outcome))
                .register(registry)
                .increment();
    }

    /**
     * Reconciliation findings produced by the nightly job (Phase 10).
     * The job is findings-only — any non-zero rate indicates a drift
     * that ops needs to investigate.
     */
    public void reconciliationFinding(String kind) {
        Counter.builder("esusu.reconciliation.finding")
                .description("Reconciliation findings emitted by the nightly job")
                .tag("kind", sanitize(kind))
                .register(registry)
                .increment();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Cheap defence against accidental high-cardinality tag values.
     * Prometheus doesn't cap label cardinality on its own, so a
     * developer accidentally passing a user ID or a phone number as a
     * tag would blow up the /prometheus scrape size. Truncating +
     * lower-casing keeps tag values predictable.
     */
    private static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) return "unknown";
        String v = raw.length() > 64 ? raw.substring(0, 64) : raw;
        return v.toLowerCase();
    }
}
