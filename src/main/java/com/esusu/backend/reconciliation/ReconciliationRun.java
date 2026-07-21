package com.esusu.backend.reconciliation;

import com.esusu.backend.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One invocation of the reconciliation job (spec §12).
 *
 * <p>Header table for {@code reconciliation_findings} — makes the admin
 * "list last N runs" view an O(1) query instead of an aggregation, and
 * gives per-run metrics (how many rows scanned, how many findings
 * raised, elapsed time) their own natural home.
 *
 * <p>Never deleted or overwritten — a full audit history of every run
 * survives even after the corresponding findings are resolved.
 */
@Entity
@Table(name = "reconciliation_runs")
public class ReconciliationRun extends BaseEntity {

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    /** Inclusive lower bound of the reconciliation window (the local rows we're comparing). */
    @Column(name = "window_start", nullable = false)
    private Instant windowStart;

    /** Exclusive upper bound of the reconciliation window. */
    @Column(name = "window_end", nullable = false)
    private Instant windowEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ReconciliationRunStatus status = ReconciliationRunStatus.RUNNING;

    @Column(name = "contributions_checked", nullable = false)
    private int contributionsChecked = 0;

    @Column(name = "payouts_checked", nullable = false)
    private int payoutsChecked = 0;

    @Column(name = "loans_checked", nullable = false)
    private int loansChecked = 0;

    @Column(name = "findings_count", nullable = false)
    private int findingsCount = 0;

    @Column(name = "error_message", length = 2048)
    private String errorMessage;

    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public Instant getWindowStart() { return windowStart; }
    public void setWindowStart(Instant windowStart) { this.windowStart = windowStart; }

    public Instant getWindowEnd() { return windowEnd; }
    public void setWindowEnd(Instant windowEnd) { this.windowEnd = windowEnd; }

    public ReconciliationRunStatus getStatus() { return status; }
    public void setStatus(ReconciliationRunStatus status) { this.status = status; }

    public int getContributionsChecked() { return contributionsChecked; }
    public void setContributionsChecked(int v) { this.contributionsChecked = v; }

    public int getPayoutsChecked() { return payoutsChecked; }
    public void setPayoutsChecked(int v) { this.payoutsChecked = v; }

    public int getLoansChecked() { return loansChecked; }
    public void setLoansChecked(int v) { this.loansChecked = v; }

    public int getFindingsCount() { return findingsCount; }
    public void setFindingsCount(int v) { this.findingsCount = v; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
}
