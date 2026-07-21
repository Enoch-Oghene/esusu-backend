-- =============================================================================
-- V12__notifications.sql
-- Outbound notification records (§11).
--
-- Written BEFORE the provider send call so we always have an audit trail of
-- what was attempted, even if the sender crashes mid-call. status transitions
-- PENDING → SENT / FAILED / DELIVERED as the send progresses, hence the
-- version column for optimistic locking (unlike audit_logs which are truly
-- append-only).
--
-- payload holds the fully-rendered message body (SMS text, push JSON, email
-- HTML) — so the audit trail captures exactly what would have hit the wire.
-- =============================================================================

CREATE TABLE notifications (
    id              UUID         PRIMARY KEY,
    user_id         UUID         NOT NULL,
    type            VARCHAR(32)  NOT NULL,
    channel         VARCHAR(16)  NOT NULL,
    payload         TEXT         NOT NULL,
    sent_at         TIMESTAMPTZ,
    status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    failure_reason  VARCHAR(512),
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT notifications_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT notifications_type_check
        CHECK (type IN (
            'CONTRIBUTION_DUE', 'CONTRIBUTION_RECEIVED',
            'PAYOUT_SCHEDULED', 'PAYOUT_COMPLETED', 'PAYOUT_OTP_REQUIRED',
            'LOAN_REPAYMENT_DUE', 'KYC_STATUS_CHANGED', 'SUSPICIOUS_LOGIN'
        )),
    CONSTRAINT notifications_channel_check
        CHECK (channel IN ('PUSH', 'SMS', 'EMAIL')),
    CONSTRAINT notifications_status_check
        CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'DELIVERED'))
);

-- "Show me this user's inbox" — reverse-chronological is the natural sort.
CREATE INDEX notifications_user_created_idx
    ON notifications (user_id, created_at);

-- Worker query: "give me the next batch of PENDING notifications to send."
CREATE INDEX notifications_status_created_idx
    ON notifications (status, created_at);

-- Occasional analytics: send-volume by channel.
CREATE INDEX notifications_channel_idx
    ON notifications (channel);
