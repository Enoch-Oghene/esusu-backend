package com.esusu.backend.reconciliation;

/**
 * The kind of discrepancy between local state and Monnify's upstream
 * state discovered during a reconciliation run (spec §12).
 *
 * <p>Deliberately narrow — every finding either points at "we have
 * something Monnify doesn't" (LOCAL_MISSING is the mirror), a mismatch
 * on a specific field, or a transport-level failure to check.
 *
 * <p>Findings are recorded, NEVER auto-corrected. Admin decides
 * whether to reset local state, contact Monnify, or write it off.
 */
public enum ReconciliationFindingType {
    /** Local row references a Monnify transaction that doesn't exist upstream. */
    UPSTREAM_MISSING,
    /**
     * Upstream transaction exists but has no corresponding local row.
     * Currently not detected by Phase 10's per-reference lookup approach —
     * reserved for the future bulk-list reconciliation path.
     */
    LOCAL_MISSING,
    /** Local status vs upstream status disagree (e.g. we say PAID, Monnify says PENDING). */
    STATUS_MISMATCH,
    /** Local amount vs upstream amount disagree beyond rounding tolerance. */
    AMOUNT_MISMATCH,
    /** Local reference and upstream reference disagree in a way we can't reconcile. */
    REFERENCE_MISMATCH,
    /** The upstream call itself errored — network, 5xx, malformed response. */
    UPSTREAM_ERROR
}
