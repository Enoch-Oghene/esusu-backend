-- =============================================================================
-- V15__notifications_expansion.sql
-- Phase 8 expansion of the notifications table:
--   1. Add IN_APP as a valid channel — the in-app inbox rendered by the client
--      is a first-class channel, not a special-cased projection.
--   2. Add the loan / group event types Phase 7 introduced but Phase 0's
--      original enumeration didn't cover.
--   3. Add read_at TIMESTAMPTZ NULL to support the mark-read inbox concept.
--      For non-IN_APP channels this stays null forever (SMS/push/email have
--      no client-side "read" signal at Phase 8's scope); IN_APP rows get
--      stamped when the user calls POST /notifications/{id}/mark-read.
-- =============================================================================

ALTER TABLE notifications
    DROP CONSTRAINT notifications_type_check;
ALTER TABLE notifications
    ADD CONSTRAINT notifications_type_check CHECK (type IN (
        -- Phase 0 originals:
        'CONTRIBUTION_DUE', 'CONTRIBUTION_RECEIVED',
        'PAYOUT_SCHEDULED', 'PAYOUT_COMPLETED', 'PAYOUT_OTP_REQUIRED',
        'LOAN_REPAYMENT_DUE', 'KYC_STATUS_CHANGED', 'SUSPICIOUS_LOGIN',
        -- Phase 8 additions to cover loan + group lifecycle events:
        'LOAN_REQUESTED', 'LOAN_APPROVED', 'LOAN_REJECTED',
        'LOAN_DISBURSED', 'LOAN_REPAID',
        'GROUP_JOIN_REQUESTED', 'GROUP_MEMBER_APPROVED', 'GROUP_MEMBER_REJECTED'
    ));

ALTER TABLE notifications
    DROP CONSTRAINT notifications_channel_check;
ALTER TABLE notifications
    ADD CONSTRAINT notifications_channel_check CHECK (channel IN (
        'IN_APP', 'PUSH', 'SMS', 'EMAIL'
    ));

ALTER TABLE notifications
    ADD COLUMN read_at TIMESTAMPTZ NULL;

-- Partial index for "give me my unread inbox" — the most frequent read pattern.
CREATE INDEX notifications_user_unread_idx
    ON notifications (user_id, created_at)
    WHERE channel = 'IN_APP' AND read_at IS NULL;
