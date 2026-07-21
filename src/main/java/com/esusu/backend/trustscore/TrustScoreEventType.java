package com.esusu.backend.trustscore;

/**
 * The behavioural event that changed a user's trust score.
 *
 * <p>The four spec-mandated values ({@code ON_TIME_PAYMENT},
 * {@code LATE_PAYMENT}, {@code DEFAULT}, {@code LOAN_REPAID}) come from §3.
 * The three additional values are for events referenced in later phases
 * but not enumerated in §3:
 *
 * <ul>
 *   <li>{@code CONTRIBUTION_MISSED} — distinct from {@code LATE_PAYMENT}: a
 *       missed cycle that never eventually paid (§5).</li>
 *   <li>{@code LOAN_APPROVED} — positive-signal event on eligibility approval (§9).</li>
 *   <li>{@code MANUAL_ADJUSTMENT} — admin-initiated correction with a reason
 *       recorded in the row's {@code description} (audit trail requirement).</li>
 * </ul>
 *
 * <p>The score delta associated with each event is a service-layer concern,
 * not an enum property — it may change over time as the trust model evolves.
 */
public enum TrustScoreEventType {
    ON_TIME_PAYMENT,
    LATE_PAYMENT,
    DEFAULT,
    LOAN_REPAID,
    CONTRIBUTION_MISSED,
    LOAN_APPROVED,
    MANUAL_ADJUSTMENT,
    /**
     * Phase 10: a previously-PAID contribution was reversed / charged back
     * via Monnify (§10). Stronger negative signal than {@code LATE_PAYMENT}
     * (a small delay) but less severe than {@code DEFAULT} (loan write-off)
     * — the contributor's payment landed and then reversed, which is a
     * counterparty-risk signal even if the reversal wasn't the contributor's
     * fault (e.g. card issuer initiated the chargeback).
     */
    CONTRIBUTION_CHARGEBACK
}
