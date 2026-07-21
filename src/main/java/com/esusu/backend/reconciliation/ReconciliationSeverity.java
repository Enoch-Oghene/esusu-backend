package com.esusu.backend.reconciliation;

/**
 * Operational severity of a reconciliation finding. Purely a signal for
 * downstream alerting (Phase 11+); the reconciliation job itself never
 * changes behavior based on severity.
 *
 * <ul>
 *   <li>{@link #INFO} — expected discrepancy (e.g. RESERVED_ACCOUNT
 *       contribution has no Monnify Init Transaction record because
 *       we never called it).</li>
 *   <li>{@link #WARN} — real inconsistency that likely needs an admin
 *       to look at (e.g. status mismatch on a completed transaction).</li>
 *   <li>{@link #CRITICAL} — money-visible discrepancy that needs an
 *       urgent human decision (e.g. amount mismatch).</li>
 * </ul>
 */
public enum ReconciliationSeverity {
    INFO,
    WARN,
    CRITICAL
}
