-- =============================================================================
-- V20__direct_debit_mandates.sql
--
-- Cheat Sheet P2 — Direct Debit Mandates. The ajo story:
--   Members grant a mandate against their linked bank at (or shortly after)
--   signup. When a contribution comes due, the group's contribution flow
--   can be set to `paymentMethod = DIRECT_DEBIT`, which pulls funds via
--   the mandate without the user re-entering card / OTP data. Same
--   mechanism powers automatic loan repayments.
--
-- Every column mirrors the Monnify Direct Debit mandate response shape
-- so a full read of the row can be reconstructed without a Monnify call.
-- The `merchant_reference` we send in on create is our idempotency anchor
-- (unique index below).
-- =============================================================================

CREATE TABLE direct_debit_mandates (
    id                        UUID           PRIMARY KEY,
    user_id                   UUID           NOT NULL,

    -- Our merchant-supplied stable reference (idempotency key on Monnify create).
    merchant_reference        VARCHAR(64)    NOT NULL,

    -- Monnify's own mandate code, returned on create.
    monnify_mandate_code      VARCHAR(128),

    status                    VARCHAR(32)    NOT NULL DEFAULT 'PENDING',

    -- The max debitable amount authorized on the mandate.
    mandate_amount            NUMERIC(19, 4) NOT NULL,

    -- Human description ("Monthly Esusu contribution", "Loan repayment", …).
    description               VARCHAR(255),

    -- Bank details the mandate is written against.
    payer_account_number      VARCHAR(20)    NOT NULL,
    payer_account_bank_code   VARCHAR(16)    NOT NULL,
    payer_account_name        VARCHAR(255),

    -- What Monnify hands back on create — the URL a customer opens to
    -- authorize the mandate with their bank. Valid for 30 days per docs.
    authorization_link        VARCHAR(1024),
    authorization_message     VARCHAR(1024),

    start_date                TIMESTAMPTZ,
    end_date                  TIMESTAMPTZ,

    activated_at              TIMESTAMPTZ,
    cancelled_at              TIMESTAMPTZ,
    failure_reason            VARCHAR(512),

    version                   BIGINT         NOT NULL DEFAULT 0,
    created_at                TIMESTAMPTZ    NOT NULL,
    updated_at                TIMESTAMPTZ    NOT NULL,

    CONSTRAINT ddm_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ddm_amount_positive
        CHECK (mandate_amount > 0),
    CONSTRAINT ddm_status_check
        CHECK (status IN (
            'PENDING',
            'PENDING_AUTHORIZATION',
            'PENDING_ACTIVATION',
            'ACTIVATED',
            'AUTHORIZATION_EXPIRED',
            'EXPIRED',
            'CANCELLED',
            'SUSPENDED',
            'FAILED'
        ))
);

-- Our merchant_reference is the idempotency anchor. Every attempt at
-- creating "the user's mandate against bank X" reuses the same reference.
CREATE UNIQUE INDEX ddm_merchant_ref_uk ON direct_debit_mandates (merchant_reference);

-- Reverse lookup from webhook / requery payload.
CREATE UNIQUE INDEX ddm_monnify_code_uk
    ON direct_debit_mandates (monnify_mandate_code)
    WHERE monnify_mandate_code IS NOT NULL;

-- Common query: fetch a user's active (ACTIVATED) mandate. Partial index
-- keeps it tight since a user typically has one ACTIVATED mandate at a
-- time.
CREATE INDEX ddm_user_active_idx
    ON direct_debit_mandates (user_id)
    WHERE status = 'ACTIVATED';

CREATE INDEX ddm_user_status_idx ON direct_debit_mandates (user_id, status);

-- =============================================================================
-- Every debit call against a mandate produces one row here. Ties debits
-- back to the mandate and, when the debit is for a contribution or a
-- loan repayment, to the domain row so wallet + ledger reconciliation
-- has a full trail.
-- =============================================================================
CREATE TABLE direct_debit_mandate_debits (
    id                  UUID           PRIMARY KEY,
    mandate_id          UUID           NOT NULL,

    -- Our merchant payment reference — idempotency anchor on the Monnify
    -- debit endpoint. Same reference on retry returns the original result.
    payment_reference   VARCHAR(64)    NOT NULL,

    amount              NUMERIC(19, 4) NOT NULL,
    narration           VARCHAR(255),

    -- Monnify's transaction reference for the debit, when returned.
    monnify_txn_ref     VARCHAR(255),

    -- Debit lifecycle: PENDING -> SUCCESS / FAILED. Requery is used when
    -- the initial debit response is PENDING.
    status              VARCHAR(32)    NOT NULL DEFAULT 'PENDING',
    failure_reason      VARCHAR(512),

    -- Optional back-links so we can reconcile: a debit typically funds
    -- a Contribution (paymentMethod=DIRECT_DEBIT) or a Loan repayment.
    contribution_id     UUID,
    loan_id             UUID,

    completed_at        TIMESTAMPTZ,
    version             BIGINT         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ    NOT NULL,
    updated_at          TIMESTAMPTZ    NOT NULL,

    CONSTRAINT ddmd_mandate_fk
        FOREIGN KEY (mandate_id) REFERENCES direct_debit_mandates (id) ON DELETE RESTRICT,
    CONSTRAINT ddmd_amount_positive
        CHECK (amount > 0),
    CONSTRAINT ddmd_status_check
        CHECK (status IN ('PENDING', 'SUCCESS', 'FAILED'))
);

CREATE UNIQUE INDEX ddmd_payment_ref_uk ON direct_debit_mandate_debits (payment_reference);
CREATE INDEX ddmd_mandate_idx    ON direct_debit_mandate_debits (mandate_id);
CREATE INDEX ddmd_contribution_idx ON direct_debit_mandate_debits (contribution_id)
    WHERE contribution_id IS NOT NULL;
