package com.esusu.backend.mandate;

/**
 * Lifecycle states of a Direct Debit mandate. Mirrors the strings
 * Monnify returns on the {@code mandateStatus} field of their
 * mandate responses, per the Direct Debit docs page. Kept as an
 * enum here so the domain layer doesn't sprinkle raw string
 * comparisons.
 *
 * <p>The typical happy path is:
 * <pre>
 *   PENDING → PENDING_AUTHORIZATION → PENDING_ACTIVATION → ACTIVATED
 * </pre>
 * <p>Sad paths land on {@code AUTHORIZATION_EXPIRED} (customer didn't
 * click the auth link in 30 days), {@code EXPIRED} (past end date),
 * {@code CANCELLED} (merchant cancelled), {@code SUSPENDED} (bank
 * suspended), or {@code FAILED} (our local terminal state when create
 * itself blew up before Monnify persisted anything).
 */
public enum MandateStatus {
    /** Local state — create request accepted but Monnify not yet responded. */
    PENDING,
    /** Awaiting customer to click the authorization link. */
    PENDING_AUTHORIZATION,
    /** Customer authorized, waiting on their bank to activate. */
    PENDING_ACTIVATION,
    /** Ready to debit. */
    ACTIVATED,
    /** Customer didn't authorize within the 30-day link window. */
    AUTHORIZATION_EXPIRED,
    /** Mandate is past its end date. */
    EXPIRED,
    /** Merchant explicitly cancelled the mandate. */
    CANCELLED,
    /** Customer's bank suspended the mandate. */
    SUSPENDED,
    /** Terminal local failure — create couldn't reach Monnify successfully. */
    FAILED
}
