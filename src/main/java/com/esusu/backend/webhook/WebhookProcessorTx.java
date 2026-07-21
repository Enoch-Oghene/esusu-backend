package com.esusu.backend.webhook;

import com.esusu.backend.observability.EsusuMetrics;
import com.esusu.backend.webhook.handler.WebhookEventHandler;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional core of webhook processing — loads a persisted event,
 * runs its handler inside a transaction, and records the outcome.
 * Intentionally NOT annotated {@code @Async}; the async wrapping lives
 * on {@link MonnifyWebhookProcessor} so Spring's proxy actually
 * intercepts (Phase 8 handoff bug #10 — self-invocation bypasses the
 * proxy).
 *
 * <p>Two entry points:
 * <ul>
 *   <li>{@link #processSync} — {@code REQUIRED} — the happy-path
 *       processing. Handler writes commit atomically with the status
 *       update. Exceptions unwind everything.</li>
 *   <li>{@link #recordFailure} — {@code REQUIRES_NEW} — records the
 *       FAILED status in a fresh transaction so the error message
 *       survives even after the outer processSync tx rolls back with
 *       the handler's partial writes. Phase 10: also increments
 *       {@code attempt_count} (which the rolled-back processSync
 *       transaction lost) and stamps {@code next_attempt_at} using
 *       the configured backoff schedule so the retry scheduler
 *       spaces attempts out.</li>
 * </ul>
 */
@Service
@Profile({"sandbox", "live"})
public class WebhookProcessorTx {

    private static final Logger log = LoggerFactory.getLogger(WebhookProcessorTx.class);

    private final WebhookEventRepository events;
    private final ObjectMapper mapper;
    private final Map<String, WebhookEventHandler> handlersByType;
    private final WebhookRetryProperties retryProps;
    private final EsusuMetrics metrics;

    public WebhookProcessorTx(WebhookEventRepository events,
                              ObjectMapper mapper,
                              List<WebhookEventHandler> handlers,
                              WebhookRetryProperties retryProps,
                              EsusuMetrics metrics) {
        this.events = events;
        this.mapper = mapper;
        this.retryProps = retryProps;
        this.metrics = metrics;
        Map<String, WebhookEventHandler> registry = new HashMap<>();
        for (WebhookEventHandler h : handlers) {
            registry.put(h.eventType(), h);
        }
        this.handlersByType = Map.copyOf(registry);
        log.info("WebhookProcessorTx initialized with handlers for: {} (retry cap={}, backoffs={})",
                handlersByType.keySet(), retryProps.attemptCap(), retryProps.backoffs());
    }

    /**
     * Runs the handler for a webhook event. Throws on handler failure;
     * caller is responsible for calling {@link #recordFailure} in a
     * new tx afterward.
     *
     * <p>Accepts rows in status {@code RECEIVED} (first attempt or
     * retry re-drive that already reset status). Any other status is
     * a no-op — idempotent guard against a re-drive that arrived after
     * the row already progressed.
     */
    @Transactional
    public void processSync(UUID webhookEventId) {
        WebhookEvent event = events.findById(webhookEventId).orElseThrow(() ->
                new IllegalStateException("webhook_events row " + webhookEventId + " not found"));

        if (event.getProcessingStatus() != WebhookProcessingStatus.RECEIVED) {
            log.warn("Webhook {} in status {} - skipping processing (expected RECEIVED)",
                    webhookEventId, event.getProcessingStatus());
            return;
        }

        event.setAttemptCount(event.getAttemptCount() + 1);
        String eventType = event.getEventType();
        WebhookEventHandler handler = handlersByType.get(eventType);

        if (handler == null) {
            // Unknown type: Phase 9 default A — log-only, mark PROCESSED.
            // Keeps Monnify's informational events (SETTLEMENT_COMPLETED,
            // etc.) from cluttering the FAILED bucket while a handler
            // for them can still be added later without touching this file.
            event.setProcessingStatus(WebhookProcessingStatus.PROCESSED);
            event.setProcessingError("No handler registered for eventType=" + eventType);
            event.setProcessedAt(Instant.now());
            event.setNextAttemptAt(null);
            events.save(event);
            log.info("Webhook {} type={} PROCESSED (no handler)", webhookEventId, eventType);
            return;
        }

        JsonNode payload;
        try {
            payload = mapper.readTree(event.getRawPayload());
        } catch (Exception e) {
            throw new IllegalStateException("Cannot parse persisted raw_payload: " + e.getMessage(), e);
        }
        JsonNode eventData = payload == null ? MissingNode.getInstance() : payload.get("eventData");
        if (eventData == null || eventData.isNull()) {
            eventData = MissingNode.getInstance();
        }

        handler.handle(event, eventData);

        event.setProcessingStatus(WebhookProcessingStatus.PROCESSED);
        event.setProcessingError(null);
        event.setProcessedAt(Instant.now());
        event.setNextAttemptAt(null);  // clear any backoff — we succeeded
        events.save(event);
        log.info("Webhook {} type={} PROCESSED (handler={}, attempts={})",
                webhookEventId, eventType, handler.getClass().getSimpleName(),
                event.getAttemptCount());
    }

    /**
     * Records a FAILED outcome in a fresh transaction so the error
     * message persists even after {@link #processSync} unwinds. Called
     * from {@link MonnifyWebhookProcessor}'s catch block.
     *
     * <p>Phase 10 additions:
     * <ul>
     *   <li>Increments {@code attempt_count} — {@link #processSync}'s
     *       increment rolled back with the handler's transaction, so
     *       counting failures against the retry cap requires re-doing
     *       the bump here.</li>
     *   <li>Stamps {@code next_attempt_at} using
     *       {@link WebhookRetryProperties#nextAttemptAfterFailure} so
     *       persistent failures rest between attempts.</li>
     * </ul>
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(UUID webhookEventId, String errorMessage) {
        WebhookEvent event = events.findById(webhookEventId).orElse(null);
        if (event == null) {
            log.warn("recordFailure: webhook {} not found", webhookEventId);
            return;
        }
        int newAttemptCount = event.getAttemptCount() + 1;
        event.setAttemptCount(newAttemptCount);
        event.setProcessingStatus(WebhookProcessingStatus.FAILED);
        event.setProcessingError(truncate(errorMessage, 2048));
        event.setProcessedAt(Instant.now());
        event.setNextAttemptAt(retryProps.nextAttemptAfterFailure(newAttemptCount, Instant.now()));
        events.save(event);
        log.warn("Webhook {} recorded FAILED attempt={} nextAttemptAt={} error={}",
                webhookEventId, newAttemptCount, event.getNextAttemptAt(), errorMessage);
    }

    /**
     * Marks a row DEAD_LETTER — used by the retry scheduler when
     * attempt_count has reached the cap. Distinct from
     * {@link #recordFailure} because it does NOT increment
     * attempt_count and does not schedule another attempt.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markDeadLetter(UUID webhookEventId, String reason) {
        WebhookEvent event = events.findById(webhookEventId).orElse(null);
        if (event == null) {
            log.warn("markDeadLetter: webhook {} not found", webhookEventId);
            return;
        }
        if (event.getProcessingStatus() == WebhookProcessingStatus.DEAD_LETTER) {
            return;  // idempotent
        }
        event.setProcessingStatus(WebhookProcessingStatus.DEAD_LETTER);
        event.setProcessingError(truncate(reason, 2048));
        event.setNextAttemptAt(null);
        events.save(event);
        // Phase 13 metric: MONITORING.md flags any non-zero rate as
        // page-worthy — these are transactions we couldn't process
        // end-to-end after exhausting the retry budget.
        metrics.webhookDeadLettered(event.getEventType());
        log.warn("Webhook {} moved to DEAD_LETTER (attempts={}, reason={})",
                webhookEventId, event.getAttemptCount(), reason);
    }

    /**
     * Admin re-drive: hard-reset a row so the retry scheduler will pick
     * it up immediately, regardless of prior status. attempt_count goes
     * back to 0 so the row gets a full N tries again — an admin only
     * hits this button when they've addressed the underlying cause.
     *
     * <p>Same tx propagation as {@link #recordFailure} — the caller
     * (admin controller) has no enclosing transaction of its own, and
     * REQUIRES_NEW makes the intent explicit.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean adminReset(UUID webhookEventId) {
        WebhookEvent event = events.findById(webhookEventId).orElse(null);
        if (event == null) return false;
        WebhookProcessingStatus s = event.getProcessingStatus();
        // Only rows that are stuck or terminal are eligible. Currently-processing
        // rows (RECEIVED with in-flight async) would race, so guard.
        if (s == WebhookProcessingStatus.INVALID_SIGNATURE
                || s == WebhookProcessingStatus.DUPLICATE) {
            return false;
        }
        event.setProcessingStatus(WebhookProcessingStatus.RECEIVED);
        event.setProcessingError(null);
        event.setProcessedAt(null);
        event.setNextAttemptAt(null);
        event.setAttemptCount(0);
        events.save(event);
        log.warn("Webhook {} ADMIN-RESET to RECEIVED (attempts cleared)", webhookEventId);
        return true;
    }

    /**
     * Prepares a FAILED row for automated re-drive by the retry
     * scheduler. Distinct from {@link #adminReset} in that
     * attempt_count is preserved — the retry cap must engage after N
     * total failures regardless of how the retries are triggered.
     *
     * <p>Runs in its own transaction so it commits before the async
     * processor thread reads the row — otherwise processSync would
     * still see status=FAILED and skip.
     *
     * @return true if the row was successfully reset; false if the row
     *         was in a non-retryable state (e.g. already PROCESSED,
     *         DEAD_LETTER, RECEIVED)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean resetForRetry(UUID webhookEventId) {
        WebhookEvent event = events.findById(webhookEventId).orElse(null);
        if (event == null) return false;
        if (event.getProcessingStatus() != WebhookProcessingStatus.FAILED) {
            // Already RECEIVED (still pending initial dispatch) or terminal.
            // The retry scheduler shouldn't have called us; be defensive.
            return event.getProcessingStatus() == WebhookProcessingStatus.RECEIVED;
        }
        event.setProcessingStatus(WebhookProcessingStatus.RECEIVED);
        event.setProcessingError(null);
        event.setProcessedAt(null);
        event.setNextAttemptAt(null);
        // NOTE: attempt_count preserved — the cap check depends on it.
        events.save(event);
        return true;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
