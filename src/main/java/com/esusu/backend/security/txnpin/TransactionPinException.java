package com.esusu.backend.security.txnpin;

/**
 * Base type for transaction-PIN failures raised by
 * {@link TransactionPinAspect}. Sub-cases discriminate on how the check
 * failed so the HTTP layer can map to different statuses.
 */
public class TransactionPinException extends RuntimeException {

    public enum Reason {
        /** User has never enrolled a PIN. Client should route to enrolment. */
        NOT_SET,
        /** Request didn't carry the X-Transaction-Pin header. */
        HEADER_MISSING,
        /** Provided PIN doesn't match the stored hash. */
        MISMATCH,
        /** Too many failed PIN attempts in the window — user is locked out. */
        LOCKED
    }

    private final Reason reason;

    public TransactionPinException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
