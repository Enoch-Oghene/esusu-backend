package com.esusu.backend.bulkpayout;

/**
 * Batch-level status of a bulk payout.
 * <ul>
 *   <li>{@code PENDING}     — local state before Monnify responded.</li>
 *   <li>{@code IN_PROGRESS} — Monnify accepted, still processing.</li>
 *   <li>{@code COMPLETED}   — every item succeeded.</li>
 *   <li>{@code PARTIAL}     — some items succeeded, others failed
 *                             (Monnify's default {@code onValidationFailure=CONTINUE}
 *                             lets a batch land here).</li>
 *   <li>{@code FAILED}      — batch was rejected outright.</li>
 * </ul>
 */
public enum BulkPayoutStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    PARTIAL,
    FAILED
}
