package com.esusu.backend.payout;

/**
 * How a payout is executed against Monnify (§6).
 *
 * <p>{@link #PAYCODE} is a payout mechanism — the recipient collects cash
 * at a Moniepoint agent using a generated code. This is distinct from the
 * Offline Collections API (a collection mechanism, see contribution
 * {@code PaymentMethod.OFFLINE_CASH}).
 */
public enum PayoutMethod {
    SINGLE_TRANSFER,
    BULK_TRANSFER,
    PAYCODE
}
