package com.esusu.backend.notification;

/**
 * The event that triggered a notification. Values must match the
 * {@code notifications_type_check} DB constraint (see V12 + V15
 * migrations).
 *
 * <p>Phase 0 originals cover the core events from spec §11
 * (contribution, payout, KYC, security). Phase 8 additions cover the
 * loan and group-membership lifecycle events that Phase 4 and 7
 * introduced.
 */
public enum NotificationType {
    // Contribution + payout (Phase 0):
    CONTRIBUTION_DUE,
    CONTRIBUTION_RECEIVED,
    PAYOUT_SCHEDULED,
    PAYOUT_COMPLETED,
    PAYOUT_OTP_REQUIRED,
    // Loans + KYC + security (Phase 0):
    LOAN_REPAYMENT_DUE,
    KYC_STATUS_CHANGED,
    SUSPICIOUS_LOGIN,
    // Phase 8 additions:
    LOAN_REQUESTED,
    LOAN_APPROVED,
    LOAN_REJECTED,
    LOAN_DISBURSED,
    LOAN_REPAID,
    GROUP_JOIN_REQUESTED,
    GROUP_MEMBER_APPROVED,
    GROUP_MEMBER_REJECTED
}
