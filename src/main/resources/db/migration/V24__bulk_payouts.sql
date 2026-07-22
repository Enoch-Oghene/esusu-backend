-- =============================================================================
-- V24__bulk_payouts.sql
--
-- Cheat Sheet P9 — Bulk Transfer. Ajo user story:
--   The group admin distributes the month-end pot to multiple members in
--   a single call (or settles late-cycle catch-up payouts). Instead of
--   firing N single transfers, one batch. Same primitive as Single
--   Transfer under the hood — this table just tracks the batch envelope
--   and the per-recipient rows so we can reconcile item-level results
--   against Monnify's batch outcome later.
--
-- Reuses the existing MonnifyDisbursementClient (single transfer) with
-- three new methods — no new client, no new local stub file — matching
-- the P4 (Payment Links) pattern of extending an existing client.
-- =============================================================================

CREATE TABLE bulk_payouts (
    id                       UUID           PRIMARY KEY,

    group_id                 UUID           NOT NULL,
    initiated_by_user_id     UUID           NOT NULL,

    -- Our merchant batch reference — idempotency anchor on Monnify's
    -- initiate call.
    batch_reference          VARCHAR(64)    NOT NULL,

    title                    VARCHAR(100),
    narration                VARCHAR(255),

    -- Merchant source disbursement wallet (from MonnifyProperties on
    -- initiate; persisted here for audit / re-issuance if the merchant's
    -- wallet ever rotates).
    source_account_number    VARCHAR(20),

    -- Sum of the item amounts — cached at insert time so we don't have
    -- to reaggregate for list views.
    total_amount             NUMERIC(19, 4) NOT NULL,

    status                   VARCHAR(32)    NOT NULL DEFAULT 'PENDING',

    -- Monnify's raw batch status verbatim for reconciliation.
    monnify_batch_status     VARCHAR(32),

    total_txns               INT,
    successful_txns          INT,
    failed_txns              INT,

    completed_at             TIMESTAMPTZ,
    failure_reason           VARCHAR(512),

    version                  BIGINT         NOT NULL DEFAULT 0,
    created_at               TIMESTAMPTZ    NOT NULL,
    updated_at               TIMESTAMPTZ    NOT NULL,

    CONSTRAINT bp_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT bp_initiator_fk
        FOREIGN KEY (initiated_by_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT bp_amount_positive
        CHECK (total_amount > 0),
    CONSTRAINT bp_status_check
        CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'PARTIAL', 'FAILED'))
);

CREATE UNIQUE INDEX bp_batch_ref_uk    ON bulk_payouts (batch_reference);
CREATE INDEX        bp_group_status_idx ON bulk_payouts (group_id, status);

-- =============================================================================
-- Per-recipient rows. Item-level failures don't roll back the whole
-- batch (Monnify's default onValidationFailure=CONTINUE); we capture the
-- outcome per row so the admin can retry just the failed ones later.
-- =============================================================================
CREATE TABLE bulk_payout_items (
    id                            UUID           PRIMARY KEY,
    bulk_payout_id                UUID           NOT NULL,

    -- Optional soft-link to a user in this group. Nullable because a
    -- caller can send funds to any NUBAN, not just group members.
    recipient_user_id             UUID,

    -- Our unique per-item reference (also the "reference" we send to
    -- Monnify inside the transactionList).
    item_reference                VARCHAR(64)    NOT NULL,

    amount                        NUMERIC(19, 4) NOT NULL,
    narration                     VARCHAR(100),
    destination_account_number    VARCHAR(20)    NOT NULL,
    destination_bank_code         VARCHAR(16)    NOT NULL,

    -- Per-item status, updated on refresh. Values mirror Monnify's
    -- transaction-level statuses (SUCCESS / FAILED / PENDING).
    status                        VARCHAR(32)    NOT NULL DEFAULT 'PENDING',
    failure_reason                VARCHAR(512),

    version                       BIGINT         NOT NULL DEFAULT 0,
    created_at                    TIMESTAMPTZ    NOT NULL,
    updated_at                    TIMESTAMPTZ    NOT NULL,

    CONSTRAINT bpi_batch_fk
        FOREIGN KEY (bulk_payout_id) REFERENCES bulk_payouts (id) ON DELETE CASCADE,
    CONSTRAINT bpi_amount_positive
        CHECK (amount > 0)
);

CREATE UNIQUE INDEX bpi_item_ref_uk ON bulk_payout_items (item_reference);
CREATE INDEX        bpi_batch_idx   ON bulk_payout_items (bulk_payout_id);
