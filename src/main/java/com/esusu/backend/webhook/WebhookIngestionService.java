package com.esusu.backend.webhook;

import com.esusu.backend.observability.EsusuMetrics;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ingestion coordinator: signature check → persist → async dispatch (§10).
 *
 * <p>Two design constraints drive this being a separate bean from the
 * controller AND from the processor:
 * <ul>
 *   <li><b>Persist BEFORE processing.</b> The raw payload MUST land in
 *       {@code webhook_events} inside a transaction that commits
 *       synchronously, so that if the JVM dies mid-processing we still
 *       have a replayable audit trail. Spec §10 requirement — no
 *       silent drops.</li>
 *   <li><b>Async processing MUST run on a different bean.</b> Spring's
 *       {@code @Async} works via a CGLIB proxy: calling an {@code @Async}
 *       method on {@code this} bypasses the proxy and runs synchronously
 *       (see Phase 8's handoff bug pattern #10). The processor lives in
 *       {@link MonnifyWebhookProcessor} so the {@code @Async} annotation
 *       actually takes effect.</li>
 * </ul>
 *
 * <p>Duplicate-detection strategy: query-first, insert-second. This is
 * safer than "insert and catch {@code DataIntegrityViolationException}"
 * because a caught constraint violation marks the enclosing transaction
 * rollback-only, and recovering from that requires either a new
 * transaction or careful use of {@code Propagation.REQUIRES_NEW} — both
 * of which invite Phase 8's transaction-boundary bug pattern (#9). The
 * partial unique index remains as a belt-and-braces defence against a
 * true race, in which case one of the concurrent inserts will 500 and
 * Monnify will retry safely.
 */
@Service
@Profile({"sandbox", "live"})
public class WebhookIngestionService {

    private static final Logger log = LoggerFactory.getLogger(WebhookIngestionService.class);

    private final WebhookEventRepository events;
    private final WebhookSignatureVerifier verifier;
    private final MonnifyWebhookProcessor processor;
    private final ObjectMapper mapper;
    private final EsusuMetrics metrics;

    public WebhookIngestionService(WebhookEventRepository events,
                                   WebhookSignatureVerifier verifier,
                                   MonnifyWebhookProcessor processor,
                                   ObjectMapper mapper,
                                   EsusuMetrics metrics) {
        this.events = events;
        this.verifier = verifier;
        this.processor = processor;
        this.mapper = mapper;
        this.metrics = metrics;
    }

    /**
     * Persists a webhook delivery. Returns immediately after commit; if
     * the delivery is accepted for processing, dispatches to the async
     * processor from the caller's thread AFTER this method returns.
     *
     * @return the id of the persisted webhook_events row plus whether it
     *         should be dispatched (true iff sig valid AND not a duplicate)
     */
    @Transactional
    public IngestionResult ingest(byte[] rawBody, String providedSignature, String sourceIp) {
        // Parse minimally — we need eventType + eventReference regardless
        // of signature validity, for the audit row. Malformed JSON is
        // still persisted (as INVALID_SIGNATURE if sig fails, or FAILED
        // if sig valid), just with null event fields.
        String rawPayload = rawBody == null ? "" : new String(rawBody, StandardCharsets.UTF_8);
        JsonNode root = parseSafe(rawPayload);
        String eventType = extractEventType(root);
        String eventReference = extractEventReference(root);

        // Phase 13 metric: every inbound envelope regardless of outcome.
        // Emitted here (not per-handler) so signature-invalid + duplicate +
        // handler-processed all get counted uniformly — the drift check
        // against contribution.processed / loan.request etc. depends on
        // this being the total-inbound line.
        metrics.webhookReceived(eventType != null ? eventType : "UNKNOWN");

        boolean sigValid = verifier.verify(rawBody, providedSignature);

        WebhookEvent row = new WebhookEvent();
        row.setEventType(eventType != null ? eventType : "UNKNOWN");
        row.setRawPayload(rawPayload);
        row.setSignature(truncate(providedSignature, 512));
        row.setSignatureValid(sigValid);
        row.setSourceIp(truncate(sourceIp, 64));

        if (!sigValid) {
            // Invalid signature: persist with sig_valid=false, terminal
            // status, no dispatch. Reference set for auditability but
            // NOT counted for duplicate detection (repo query filters on
            // sig_valid=TRUE).
            row.setEventReference(eventReference);
            row.setProcessingStatus(WebhookProcessingStatus.INVALID_SIGNATURE);
            row.setProcessedAt(Instant.now());
            row.setProcessingError("Signature verification failed");
            events.save(row);
            // Phase 13 metric: any non-zero rate is a security signal
            // (see MONITORING.md — either the shared secret rotated on
            // one side, or something is spoofing traffic).
            metrics.webhookSignatureInvalid();
            log.warn("Webhook signature INVALID type={} ref={} ip={} - persisted for audit",
                    eventType, eventReference, sourceIp);
            return new IngestionResult(row.getId(), false);
        }

        // Signature valid — check for a prior delivery with the same
        // (type, reference). Behaviour differs by prior row's terminal
        // state (Phase 10 refinement of Phase 9's flat DUPLICATE rule):
        //
        //   Prior in RECEIVED / QUEUED / PROCESSED / DUPLICATE
        //       -> new delivery is a DUPLICATE (idempotent no-op).
        //
        //   Prior in FAILED / DEAD_LETTER
        //       -> "poisoned reference" case. The original row's handler
        //          crashed OR exhausted its retry budget. A legitimate
        //          re-delivery of the same payload should be able to
        //          re-drive that same row rather than being permanently
        //          blocked. We reset the existing row to RECEIVED,
        //          clear its error + backoff, and dispatch it again.
        //          attempt_count is reset to 0 so the retry cap gives
        //          it a fresh N tries.
        //
        // The partial unique index on (event_type, event_reference)
        // WHERE signature_valid=TRUE still prevents duplicate ROWS from
        // ever landing — we mutate the existing row instead of inserting
        // a second one.
        Optional<WebhookEvent> prior = eventReference == null
                ? Optional.empty()
                : events.findFirstByEventTypeAndEventReferenceAndSignatureValidTrueOrderByCreatedAtAsc(
                        eventType, eventReference);

        if (prior.isPresent()) {
            WebhookEvent original = prior.get();
            WebhookProcessingStatus priorStatus = original.getProcessingStatus();
            if (priorStatus == WebhookProcessingStatus.FAILED
                    || priorStatus == WebhookProcessingStatus.DEAD_LETTER) {
                // Re-drive the ORIGINAL row. Do not persist a second row.
                original.setProcessingStatus(WebhookProcessingStatus.RECEIVED);
                original.setProcessingError(null);
                original.setProcessedAt(null);
                original.setNextAttemptAt(null);
                original.setAttemptCount(0);
                // Refresh the payload + signature to whatever Monnify sent
                // this time — we trust the latest delivery over an older
                // one in case Monnify has updated the transaction detail.
                original.setRawPayload(rawPayload);
                original.setSignature(truncate(providedSignature, 512));
                original.setSourceIp(truncate(sourceIp, 64));
                events.save(original);
                log.info("Webhook re-drive on redelivery id={} type={} ref={} priorStatus={}",
                        original.getId(), eventType, eventReference, priorStatus);
                return new IngestionResult(original.getId(), true);
            }
            // Persist the duplicate with event_reference=NULL so the
            // partial unique index doesn't fire. The original reference
            // is preserved in processing_error for audit.
            row.setEventReference(null);
            row.setProcessingStatus(WebhookProcessingStatus.DUPLICATE);
            row.setProcessedAt(Instant.now());
            row.setProcessingError("Duplicate of " + original.getId()
                    + " (originalRef=" + eventReference + ")");
            events.save(row);
            log.info("Webhook DUPLICATE type={} ref={} originalId={}",
                    eventType, eventReference, original.getId());
            return new IngestionResult(row.getId(), false);
        }

        row.setEventReference(eventReference);
        row.setProcessingStatus(WebhookProcessingStatus.RECEIVED);
        events.save(row);
        log.info("Webhook RECEIVED id={} type={} ref={}", row.getId(), eventType, eventReference);
        return new IngestionResult(row.getId(), true);
    }

    /**
     * Called by the controller AFTER {@link #ingest} commits, so the row
     * is durably visible to the async processor thread that loads it in
     * a fresh transaction. Splitting persist and dispatch across
     * two calls prevents the "async thread starts before the outer tx
     * commits" race Phase 8 taught us to avoid.
     */
    public void dispatchAsync(java.util.UUID webhookEventId) {
        processor.process(webhookEventId);
    }

    // ---- helpers -----------------------------------------------------------

    private JsonNode parseSafe(String rawPayload) {
        if (rawPayload == null || rawPayload.isBlank()) return null;
        try {
            return mapper.readTree(rawPayload);
        } catch (Exception e) {
            // Malformed JSON is not the caller's problem — persist the
            // raw bytes with null event fields and let the auditor
            // decide what to do.
            log.warn("Webhook payload is not valid JSON ({} bytes): {}",
                    rawPayload.length(), e.getMessage());
            return null;
        }
    }

    private static String extractEventType(JsonNode root) {
        if (root == null) return null;
        JsonNode t = root.get("eventType");
        if (t != null && !t.isNull()) return t.asText();
        // Some Monnify docs show a nested shape { "eventData": { "eventType": "..." } }
        JsonNode data = root.get("eventData");
        if (data != null) {
            JsonNode nested = data.get("eventType");
            if (nested != null && !nested.isNull()) return nested.asText();
        }
        return null;
    }

    /**
     * The idempotency anchor. Monnify's payloads carry different
     * reference-shaped fields depending on event type:
     * <ul>
     *   <li>{@code eventData.transactionReference} — Monnify's ID for a collection</li>
     *   <li>{@code eventData.paymentReference} — the reference we supplied</li>
     *   <li>{@code eventData.reference} — used on some disbursement payloads</li>
     * </ul>
     * <p>We prefer OUR reference (paymentReference / reference) over
     * Monnify's own — a resent webhook keeps our reference stable, whereas
     * Monnify's internal ID can occasionally differ across retries.
     */
    private static String extractEventReference(JsonNode root) {
        if (root == null) return null;
        JsonNode data = root.get("eventData");
        if (data == null) return null;
        for (String field : new String[]{"paymentReference", "reference", "transactionReference"}) {
            JsonNode v = data.get(field);
            if (v != null && !v.isNull() && !v.asText().isBlank()) {
                return v.asText();
            }
        }
        return null;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    /**
     * @param webhookEventId id of the persisted row
     * @param shouldDispatch true iff the row should be handed to the
     *                       async processor (sig valid, not a duplicate)
     */
    public record IngestionResult(java.util.UUID webhookEventId, boolean shouldDispatch) {}
}
