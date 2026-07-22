package com.esusu.backend.refund;

/**
 * Lifecycle of a refund. Maps roughly onto Monnify's own status strings
 * ({@code PENDING} / {@code IN_PROGRESS} / {@code COMPLETED} / {@code FAILED})
 * with two additions: {@code PENDING} covers the very short window
 * before Monnify has responded to our initiate call, and {@code REJECTED}
 * covers the case where our own validation refused to hit Monnify at
 * all (e.g. contribution wasn't PAID).
 */
public enum RefundStatus {
    /** Local state — accepted but Monnify has not yet responded. */
    PENDING,
    /** Monnify accepted the refund and is processing it. */
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    /** Our validation rejected the request before Monnify was called. */
    REJECTED
}
