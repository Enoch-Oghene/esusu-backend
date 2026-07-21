package com.esusu.backend.reconciliation;

/**
 * Lifecycle of a reconciliation run (spec §12).
 *
 * <ul>
 *   <li>{@link #RUNNING} — job started, not yet finished. If the JVM
 *       crashes mid-run, the row stays here until admin intervention.</li>
 *   <li>{@link #COMPLETED} — job finished normally. Findings (if any)
 *       have been persisted to {@code reconciliation_findings}.</li>
 *   <li>{@link #FAILED} — job aborted with an exception. The stack
 *       trace summary is captured in {@code error_message}; findings
 *       persisted before the abort remain.</li>
 * </ul>
 */
public enum ReconciliationRunStatus {
    RUNNING,
    COMPLETED,
    FAILED
}
