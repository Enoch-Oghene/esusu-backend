package com.esusu.backend.payout;

/**
 * Payout lifecycle states.
 *
 * <p>{@link #PENDING_AUTHORIZATION} is explicitly a state, not a silent
 * failure — Monnify's Single Transfer API can respond with this status
 * when MFA/OTP is required before the transfer proceeds (§6). The Payout
 * remains in this state until the OTP is submitted successfully.
 */
public enum PayoutStatus {
    SCHEDULED,
    PROCESSING,
    PENDING_AUTHORIZATION,
    COMPLETED,
    FAILED,
    REVERSED
}
