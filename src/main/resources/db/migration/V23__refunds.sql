-- =============================================================================
-- V23__refunds.sql
--
-- Cheat Sheet P5 — Refunds. Ajo user story:
--   A member paid a contribution via Monnify (checkout / reserved account /
--   direct debit / etc), and now either (a) they paid the wrong group by
--   mistake, (b) they overpaid, or (c) the group admin needs to unwind a
--   payment before the payout cycle closes. The group admin picks the
--   contribution, initiates a refund via Monnify's Refund API — Monnify
--   sends the money back to the payer's originating account (or an
--   admin-specified destination) and we debit the group wallet with a
--   REFUND ledger entry.
-- =============================================================================

CREATE TABLE refunds (
    id                             UUID           PRIMARY KEY,

    -- The Contribution being refunded (nullable — some refunds may
    -- reference an ad-hoc Monnify transaction that has no
    -- Contribution row, e.g. a Payment Link payment). Kept as a
    -- soft link (no FK) so a future contribution archival doesn't
    -- prevent refund history from surviving.
    contribution_id                UUID,

    -- The group the funds are coming out of.
    group_id                       UUID           NOT NULL,

    -- Who initiated the refund (group admin/creator).
    initiated_by_user_id           UUID           NOT NULL,

    -- Our idempotency anchor on the Monnify initiate-refund endpoint.
    refund_reference               VARCHAR(64)    NOT NULL,

    -- The original Monnify transaction reference the refund is for.
    transaction_reference          VARCHAR(255)   NOT NULL,

    amount                         NUMERIC(19, 4) NOT NULL,

    -- Monnify caps refundReason at 64 chars and customerNote at 16.
    reason                         VARCHAR(64),
    customer_note                  VARCHAR(16),

    -- Optional overrides. Monnify defaults to the original payer's account
    -- if both are null; capturing them here for audit either way.
    destination_account_number     VARCHAR(20),
    destination_account_bank_code  VARCHAR(16),

    status                         VARCHAR(32)    NOT NULL DEFAULT 'PENDING',

    -- Monnify's own status string (PENDING / IN_PROGRESS / COMPLETED / FAILED)
    -- preserved verbatim for reconciliation.
    monnify_refund_status          VARCHAR(32),
    -- FULL_REFUND / PARTIAL_REFUND
    monnify_refund_type            VARCHAR(32),
    monnify_comment                VARCHAR(512),

    completed_at                   TIMESTAMPTZ,
    failure_reason                 VARCHAR(512),

    version                        BIGINT         NOT NULL DEFAULT 0,
    created_at                     TIMESTAMPTZ    NOT NULL,
    updated_at                     TIMESTAMPTZ    NOT NULL,

    CONSTRAINT rf_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT rf_initiator_fk
        FOREIGN KEY (initiated_by_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT rf_amount_positive
        CHECK (amount > 0),
    CONSTRAINT rf_status_check
        CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'FAILED', 'REJECTED'))
);

-- Idempotency anchor.
CREATE UNIQUE INDEX rf_refund_ref_uk ON refunds (refund_reference);

-- Reverse-lookup: "has this Monnify transaction ever been refunded?"
CREATE INDEX rf_txn_ref_idx        ON refunds (transaction_reference);

-- Group's refund history for the admin view.
CREATE INDEX rf_group_status_idx   ON refunds (group_id, status);

-- Contribution-level lookup for the contribution detail view.
CREATE INDEX rf_contribution_idx   ON refunds (contribution_id)
    WHERE contribution_id IS NOT NULL;
