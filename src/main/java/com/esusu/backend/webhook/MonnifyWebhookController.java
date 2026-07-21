package com.esusu.backend.webhook;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inbound receiver for Monnify webhooks (spec §10).
 *
 * <p>Contract with Monnify:
 * <ul>
 *   <li>Accepts POST with JSON body.</li>
 *   <li>Signature header {@code monnify-signature} carries an
 *       HMAC-SHA512 hex digest of the RAW body bytes with the shared
 *       webhook secret.</li>
 *   <li>Returns 200 for every well-formed HTTP request — including
 *       ones that fail signature verification (chosen Phase 9 default B).
 *       Non-2xx responses trigger Monnify's retry loop, which would
 *       storm us for corrupted deliveries. The row is persisted with
 *       {@code processing_status=INVALID_SIGNATURE} for later audit
 *       either way.</li>
 * </ul>
 *
 * <p>Raw body reading: {@code @RequestBody byte[]} bypasses Jackson so
 * the exact bytes Monnify signed are what we compute HMAC over. Any
 * whitespace, encoding, or key-order normalisation would break the
 * signature. The controller passes those bytes to
 * {@link WebhookIngestionService} which handles verification, persist,
 * and dispatch.
 *
 * <p>Endpoint is exempt from JWT auth via {@code SecurityConfig}'s
 * PUBLIC_PATHS list — Monnify's servers can't obtain a bearer token.
 * Authentication IS enforced, just by the signature check instead.
 *
 * <p>Profile-scoped to {@code sandbox / live} because the ingestion +
 * processing beans require {@link com.esusu.backend.monnify.MonnifyProperties}
 * — which the {@code local} profile doesn't bind. In {@code local}
 * the mapping simply isn't registered, so a request 404s.
 */
@RestController
@RequestMapping("/api/v1/webhooks")
@Profile({"sandbox", "live"})
public class MonnifyWebhookController {

    private static final Logger log = LoggerFactory.getLogger(MonnifyWebhookController.class);

    /**
     * Monnify's documented header name for the HMAC-SHA512 signature.
     * HTTP header matching is case-insensitive so upper-case variants
     * also work; the constant is lowercase to match the docs.
     */
    private static final String SIGNATURE_HEADER = "monnify-signature";

    private final WebhookIngestionService ingestion;

    public MonnifyWebhookController(WebhookIngestionService ingestion) {
        this.ingestion = ingestion;
    }

    @PostMapping(
            path = "/monnify",
            consumes = MediaType.ALL_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> receive(
            @RequestBody(required = false) byte[] rawBody,
            @RequestHeader(name = SIGNATURE_HEADER, required = false) String signature,
            HttpServletRequest request) {

        String sourceIp = extractSourceIp(request);
        int bodyLen = rawBody == null ? 0 : rawBody.length;
        log.info("Webhook received bytes={} sig_present={} sourceIp={}",
                bodyLen, signature != null, sourceIp);

        WebhookIngestionService.IngestionResult result;
        try {
            result = ingestion.ingest(rawBody, signature, sourceIp);
        } catch (Exception e) {
            // Persist-time failure (DB down, etc.). Return 200 anyway —
            // Monnify's retry storm would just make things worse. Log
            // hard so ops sees it.
            log.error("Webhook ingest failed unexpectedly: {}", e.getMessage(), e);
            return ResponseEntity.ok(Map.of("accepted", false, "reason", "ingest_error"));
        }

        // Dispatch async ONLY after ingest commits — see WebhookIngestionService.dispatchAsync
        // for the rationale (the async processor loads the row in a fresh
        // tx and must see it durably visible).
        if (result.shouldDispatch()) {
            ingestion.dispatchAsync(result.webhookEventId());
        }

        return ResponseEntity.ok(Map.of(
                "accepted", true,
                "webhookEventId", result.webhookEventId().toString()
        ));
    }

    /**
     * Best-effort client IP extraction. Prefers {@code X-Forwarded-For}
     * (first hop) since real deployments sit behind a TLS-terminating
     * proxy that rewrites {@code getRemoteAddr()} to itself. For local
     * dev / direct hits, {@code getRemoteAddr()} is right.
     *
     * <p>Not authoritative (an attacker can spoof XFF); used only for
     * audit-log context, not for auth decisions.
     */
    private static String extractSourceIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        return request.getRemoteAddr();
    }
}
