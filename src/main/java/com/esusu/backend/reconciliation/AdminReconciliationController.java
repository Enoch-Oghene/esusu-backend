package com.esusu.backend.reconciliation;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin surface for the reconciliation pipeline (Phase 10):
 *
 * <ul>
 *   <li>{@code POST /api/v1/admin/reconciliation/runs} — trigger a run
 *       on-demand, defaulting to a 24-hour window ending now. Handy for
 *       ops running an ad-hoc check without waiting for the 3AM cron.</li>
 *   <li>{@code GET /api/v1/admin/reconciliation/runs} — list recent runs
 *       (paginated, newest first).</li>
 *   <li>{@code GET /api/v1/admin/reconciliation/runs/{id}/findings} —
 *       drill into a run.</li>
 *   <li>{@code GET /api/v1/admin/reconciliation/findings/open} — the
 *       across-runs unresolved queue.</li>
 *   <li>{@code POST /api/v1/admin/reconciliation/findings/{id}/resolve}
 *       — mark a finding resolved with an operator note. Idempotent.</li>
 * </ul>
 *
 * <p><b>Auth model:</b> every method gated by {@code hasRole('ADMIN')}
 * (Phase 11). Ordinary users, including Tier 3, cannot reach these
 * endpoints; only accounts with {@code users.role = 'ADMIN'} qualify.
 */
@RestController
@RequestMapping("/api/v1/admin/reconciliation")
@Profile({"sandbox", "live"})
public class AdminReconciliationController {

    private static final Logger log = LoggerFactory.getLogger(AdminReconciliationController.class);

    private final ReconciliationService service;
    private final ReconciliationRunRepository runs;
    private final ReconciliationFindingRepository findings;
    private final ReconciliationTx tx;

    public AdminReconciliationController(ReconciliationService service,
                                          ReconciliationRunRepository runs,
                                          ReconciliationFindingRepository findings,
                                          ReconciliationTx tx) {
        this.service = service;
        this.runs = runs;
        this.findings = findings;
        this.tx = tx;
    }

    // Phase 11: gated on real ADMIN role. See Role enum + JwtAuthenticationFilter.
    @PostMapping("/runs")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> triggerRun(@RequestParam(defaultValue = "24") int windowHours) {
        if (windowHours <= 0 || windowHours > 24 * 30) {
            throw new IllegalArgumentException(
                    "windowHours must be > 0 and <= 720 (30 days), got " + windowHours);
        }
        Instant end = Instant.now();
        Instant start = end.minus(Duration.ofHours(windowHours));
        log.warn("Admin-triggered reconciliation for window [{} .. {})", start, end);
        ReconciliationRun run = service.runReconciliation(start, end);
        return projectRun(run);
    }

    // Phase 11: gated on real ADMIN role. See Role enum + JwtAuthenticationFilter.
    @GetMapping("/runs")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> listRuns(@RequestParam(defaultValue = "20") int limit) {
        int cap = Math.min(Math.max(limit, 1), 100);
        return runs.findAllByOrderByStartedAtDesc(PageRequest.of(0, cap)).stream()
                .map(AdminReconciliationController::projectRun)
                .toList();
    }

    // Phase 11: gated on real ADMIN role. See Role enum + JwtAuthenticationFilter.
    @GetMapping("/runs/{runId}/findings")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> listRunFindings(@PathVariable UUID runId,
                                                     @RequestParam(defaultValue = "200") int limit) {
        int cap = Math.min(Math.max(limit, 1), 500);
        return findings.findByRunIdOrderByDetectedAtAsc(runId, PageRequest.of(0, cap)).stream()
                .map(AdminReconciliationController::projectFinding)
                .toList();
    }

    // Phase 11: gated on real ADMIN role. See Role enum + JwtAuthenticationFilter.
    @GetMapping("/findings/open")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> openFindings(@RequestParam(defaultValue = "100") int limit) {
        int cap = Math.min(Math.max(limit, 1), 500);
        return findings.findByResolvedAtIsNullOrderByDetectedAtDesc(PageRequest.of(0, cap)).stream()
                .map(AdminReconciliationController::projectFinding)
                .toList();
    }

    // Phase 11: gated on real ADMIN role. See Role enum + JwtAuthenticationFilter.
    @PostMapping("/findings/{findingId}/resolve")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> resolve(@PathVariable UUID findingId,
                                                        @RequestBody ResolveRequest req) {
        boolean ok = tx.resolveFinding(findingId, req == null ? null : req.note());
        if (!ok) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(Map.of(
                "findingId", findingId.toString(),
                "resolved", true
        ));
    }

    public record ResolveRequest(String note) {}

    // ------------------------------------------------------------------------
    // Projection helpers — keep response payloads shallow + explicit.
    // ------------------------------------------------------------------------

    private static Map<String, Object> projectRun(ReconciliationRun r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("startedAt", r.getStartedAt());
        m.put("completedAt", r.getCompletedAt());
        m.put("windowStart", r.getWindowStart());
        m.put("windowEnd", r.getWindowEnd());
        m.put("status", r.getStatus());
        m.put("contributionsChecked", r.getContributionsChecked());
        m.put("payoutsChecked", r.getPayoutsChecked());
        m.put("loansChecked", r.getLoansChecked());
        m.put("findingsCount", r.getFindingsCount());
        m.put("errorMessage", r.getErrorMessage());
        return m;
    }

    private static Map<String, Object> projectFinding(ReconciliationFinding f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.getId());
        m.put("runId", f.getRun() == null ? null : f.getRun().getId());
        m.put("entityType", f.getEntityType());
        m.put("entityId", f.getEntityId());
        m.put("findingType", f.getFindingType());
        m.put("severity", f.getSeverity());
        m.put("localState", f.getLocalState());
        m.put("upstreamState", f.getUpstreamState());
        m.put("detectedAt", f.getDetectedAt());
        m.put("resolvedAt", f.getResolvedAt());
        m.put("resolutionNote", f.getResolutionNote());
        return m;
    }
}
