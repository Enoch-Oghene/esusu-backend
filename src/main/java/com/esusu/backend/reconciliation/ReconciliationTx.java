package com.esusu.backend.reconciliation;

import com.esusu.backend.observability.EsusuMetrics;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional persistence for the reconciliation job. Split out from
 * {@link ReconciliationService} so calls cross a Spring proxy boundary
 * — otherwise self-invocation from {@code runReconciliation} would
 * bypass the {@code @Transactional} advice (Phase 8 handoff bug #13).
 *
 * <p>Every method here uses {@code REQUIRES_NEW} so each write commits
 * independently: if the reconciliation run crashes partway through,
 * findings already recorded survive, the run row is left in RUNNING
 * (visible to admin as "aborted"), and the operator can decide whether
 * to re-run.
 */
@Service
@Profile({"sandbox", "live"})
public class ReconciliationTx {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationTx.class);

    private final ReconciliationRunRepository runs;
    private final ReconciliationFindingRepository findings;
    private final EsusuMetrics metrics;

    public ReconciliationTx(ReconciliationRunRepository runs,
                            ReconciliationFindingRepository findings,
                            EsusuMetrics metrics) {
        this.runs = runs;
        this.findings = findings;
        this.metrics = metrics;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ReconciliationRun createRun(Instant windowStart, Instant windowEnd) {
        ReconciliationRun r = new ReconciliationRun();
        r.setStartedAt(Instant.now());
        r.setWindowStart(windowStart);
        r.setWindowEnd(windowEnd);
        r.setStatus(ReconciliationRunStatus.RUNNING);
        return runs.save(r);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ReconciliationRun finalizeRun(UUID runId,
                                         int contributionsChecked, int payoutsChecked,
                                         int loansChecked, int findingsCount,
                                         String errorMessage) {
        ReconciliationRun r = runs.findById(runId).orElseThrow(() ->
                new IllegalStateException("Reconciliation run " + runId + " vanished mid-run"));
        r.setContributionsChecked(contributionsChecked);
        r.setPayoutsChecked(payoutsChecked);
        r.setLoansChecked(loansChecked);
        r.setFindingsCount(findingsCount);
        r.setCompletedAt(Instant.now());
        r.setStatus(errorMessage == null
                ? ReconciliationRunStatus.COMPLETED
                : ReconciliationRunStatus.FAILED);
        r.setErrorMessage(errorMessage);
        ReconciliationRun saved = runs.save(r);
        log.info("Reconciliation run {} {} - checked contributions={} payouts={} loans={}, findings={}",
                runId, saved.getStatus(), contributionsChecked, payoutsChecked, loansChecked, findingsCount);
        return saved;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void writeFinding(ReconciliationRun run,
                             ReconciliationEntityType entityType, UUID entityId,
                             ReconciliationFindingType findingType,
                             ReconciliationSeverity severity,
                             String localState, String upstreamState) {
        ReconciliationFinding f = new ReconciliationFinding();
        f.setRun(run);
        f.setEntityType(entityType);
        f.setEntityId(entityId);
        f.setFindingType(findingType);
        f.setSeverity(severity);
        f.setLocalState(truncate(localState, 4096));
        f.setUpstreamState(truncate(upstreamState, 4096));
        f.setDetectedAt(Instant.now());
        findings.save(f);
        // Phase 13 metric: any non-zero rate is drift ops must investigate
        // (MONITORING.md). Tagged by findingType so an AMOUNT_MISMATCH
        // spike (money-critical) is separable from an UPSTREAM_ERROR
        // spike (Monnify-availability issue).
        metrics.reconciliationFinding(findingType.name());
        log.info("Reconciliation finding: run={} entity={}:{} type={} severity={}",
                run.getId(), entityType, entityId, findingType, severity);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean resolveFinding(UUID findingId, String note) {
        ReconciliationFinding f = findings.findById(findingId).orElse(null);
        if (f == null) return false;
        if (f.getResolvedAt() != null) return true;  // idempotent
        f.setResolvedAt(Instant.now());
        f.setResolutionNote(truncate(note, 1024));
        findings.save(f);
        log.info("Reconciliation finding {} resolved: {}", findingId, note);
        return true;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
