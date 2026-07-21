package com.esusu.backend.webhook;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin-only endpoints for inspecting and re-driving webhook events
 * (Phase 10).
 *
 * <p>Two operations:
 * <ul>
 *   <li>{@code GET /api/v1/admin/webhooks?status=FAILED} — list rows in
 *       a given processing status, so an operator can find something to
 *       act on. Returns a small projection (not the full raw payload)
 *       so a large payload doesn't bloat the response.</li>
 *   <li>{@code POST /api/v1/admin/webhooks/{id}/redrive} — reset the
 *       row and re-dispatch. Zeroes attempt_count so the operator gets a
 *       fresh N tries against whatever they fixed underneath. Distinct
 *       from the automated retry job's reset, which preserves
 *       attempt_count so the cap eventually engages.</li>
 * </ul>
 *
 * <p><b>Auth model:</b> gated behind {@code hasRole('ADMIN')} (Phase 11).
 * Ordinary users, including Tier 3, cannot reach these endpoints —
 * only accounts with {@code users.role = 'ADMIN'} qualify. Bootstrap
 * the first admin via the sandbox diagnostics endpoint
 * ({@code POST /api/v1/diagnostics/promote-admin}).
 */
@RestController
@RequestMapping("/api/v1/admin/webhooks")
@Profile({"sandbox", "live"})
public class AdminWebhookController {

    private static final Logger log = LoggerFactory.getLogger(AdminWebhookController.class);

    private final WebhookEventRepository events;
    private final WebhookProcessorTx tx;
    private final MonnifyWebhookProcessor processor;

    public AdminWebhookController(WebhookEventRepository events,
                                  WebhookProcessorTx tx,
                                  MonnifyWebhookProcessor processor) {
        this.events = events;
        this.tx = tx;
        this.processor = processor;
    }

    // Phase 11: gated on real ADMIN role. See Role enum + JwtAuthenticationFilter.
    @GetMapping("")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "FAILED") String status) {
        WebhookProcessingStatus s;
        try {
            s = WebhookProcessingStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            return List.of();
        }
        return events.findByProcessingStatus(s).stream()
                .map(AdminWebhookController::project)
                .toList();
    }

    // Phase 11: gated on real ADMIN role. See Role enum + JwtAuthenticationFilter.
    @PostMapping("/{id}/redrive")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> redrive(@PathVariable UUID id) {
        boolean reset = tx.adminReset(id);
        if (!reset) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "redrive_not_permitted",
                    "message", "Webhook not found or in a state that cannot be re-driven "
                            + "(INVALID_SIGNATURE / DUPLICATE are terminal for audit reasons)."
            ));
        }
        log.warn("Admin re-drive requested for webhook {}", id);
        processor.process(id);
        return ResponseEntity.accepted().body(Map.of(
                "webhookEventId", id.toString(),
                "status", "REDRIVE_DISPATCHED"
        ));
    }

    private static Map<String, Object> project(WebhookEvent e) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("eventType", e.getEventType());
        m.put("eventReference", e.getEventReference());
        m.put("processingStatus", e.getProcessingStatus());
        m.put("attemptCount", e.getAttemptCount());
        m.put("processingError", e.getProcessingError());
        m.put("processedAt", e.getProcessedAt());
        m.put("nextAttemptAt", e.getNextAttemptAt());
        m.put("createdAt", e.getCreatedAt());
        return m;
    }
}
