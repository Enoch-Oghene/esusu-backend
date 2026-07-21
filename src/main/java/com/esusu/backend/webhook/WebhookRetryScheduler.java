package com.esusu.backend.webhook;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled re-drive job for webhook rows that are either stuck in
 * {@code RECEIVED} (async processor never ran — JVM crash between commit
 * and dispatch, thread-pool overload, etc.) or sitting in {@code FAILED}
 * with attempts remaining (spec §10).
 *
 * <p>Runs on the interval defined by
 * {@code esusu.webhook.retry.scheduler-interval} (default 60s, 15s in
 * sandbox for smoke-test observability). On each tick:
 *
 * <ol>
 *   <li>Move rows whose {@code attempt_count >= cap} to
 *       {@link WebhookProcessingStatus#DEAD_LETTER}. These are the
 *       exhausted-budget rows; the retry cap protects us from an
 *       automated infinite loop against a persistently-broken handler.</li>
 *   <li>Load the retryable batch (RECEIVED or FAILED, next_attempt_at
 *       due or null, attempt_count &lt; cap), oldest first. Re-dispatch
 *       via the same {@link MonnifyWebhookProcessor#process} path
 *       Phase 9's ingestion uses — the processor handles the async
 *       thread + tx wrapping.</li>
 * </ol>
 *
 * <p>Batch size cap is deliberately small (25 per tick) so a burst of
 * stuck rows doesn't monopolise the executor. A build-up will drain
 * across successive ticks.
 *
 * <p>The retry job does NOT bump {@code attempt_count} itself — the
 * processor does that inside {@link WebhookProcessorTx#processSync} on
 * success, and {@link WebhookProcessorTx#recordFailure} bumps it on
 * failure. Together they keep the counter accurate through both paths.
 */
@Component
@Profile({"sandbox", "live"})
public class WebhookRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(WebhookRetryScheduler.class);

    /** Batch size per scheduler tick — caps the burst of re-dispatches. */
    private static final int BATCH_SIZE = 25;

    private final WebhookEventRepository events;
    private final MonnifyWebhookProcessor processor;
    private final WebhookProcessorTx tx;
    private final WebhookRetryProperties props;

    public WebhookRetryScheduler(WebhookEventRepository events,
                                 MonnifyWebhookProcessor processor,
                                 WebhookProcessorTx tx,
                                 WebhookRetryProperties props) {
        this.events = events;
        this.processor = processor;
        this.tx = tx;
        this.props = props;
    }

    @Scheduled(fixedDelayString = "${esusu.webhook.retry.scheduler-interval:PT60S}",
               initialDelayString = "PT10S")
    public void redriveDueEvents() {
        // 1. Dead-letter anything past the cap first so it doesn't get
        //    picked up in the retryable scan below.
        List<WebhookEvent> exhausted = events.findExhausted(
                props.attemptCap(), PageRequest.of(0, BATCH_SIZE));
        for (WebhookEvent e : exhausted) {
            tx.markDeadLetter(e.getId(),
                    "Attempt cap " + props.attemptCap() + " reached. Last error: "
                            + (e.getProcessingError() == null ? "n/a" : e.getProcessingError()));
        }
        if (!exhausted.isEmpty()) {
            log.warn("Retry scheduler: dead-lettered {} exhausted rows", exhausted.size());
        }

        // 2. Fetch and re-dispatch due rows. attempt_count is checked
        //    server-side by the retry query; the processor bumps it via
        //    processSync / recordFailure.
        Instant now = Instant.now();
        List<WebhookEvent> due = events.findRetryable(
                now, props.attemptCap(), PageRequest.of(0, BATCH_SIZE));
        if (due.isEmpty()) {
            log.debug("Retry scheduler: no due rows at {}", now);
            return;
        }

        // Reset FAILED rows back to RECEIVED so processSync's guard
        // (which only processes RECEIVED) lets them through. Uses the
        // dedicated resetForRetry — preserves attempt_count so the cap
        // engages after N total failures regardless of how retries were
        // triggered. Runs in its own tx per row so a redispatch that
        // fails leaves the row in a coherent state for the next tick.
        for (WebhookEvent e : due) {
            UUID id = e.getId();
            if (e.getProcessingStatus() == WebhookProcessingStatus.FAILED) {
                if (!tx.resetForRetry(id)) {
                    log.warn("Retry scheduler: could not reset {} - skipping", id);
                    continue;
                }
            }
            log.info("Retry scheduler: re-dispatching webhook {} type={} attempt={}",
                    id, e.getEventType(), e.getAttemptCount());
            processor.process(id);
        }
        log.info("Retry scheduler: dispatched {} rows for retry", due.size());
    }
}
