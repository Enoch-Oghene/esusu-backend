-- =============================================================================
-- V9__ledger.sql
-- Append-only ledger of every money movement (§3).
--
-- Reconciliation source of truth alongside Monnify's own API. Rows are
-- never updated (except status transitions) and NEVER deleted. Amount is
-- always positive; the direction column carries the sign.
--
-- source_entity_id is polymorphic (varies by source_entity_type) and
-- therefore has no FK — enforcing which table it points at is a service
-- concern, not a DB constraint.
-- =============================================================================

CREATE TABLE ledger_transactions (
    id                  UUID           PRIMARY KEY,
    source_entity_type  VARCHAR(32)    NOT NULL,
    source_entity_id    UUID           NOT NULL,
    amount              NUMERIC(19, 4) NOT NULL,
    direction           VARCHAR(16)    NOT NULL,
    monnify_reference   VARCHAR(255),
    status              VARCHAR(16)    NOT NULL DEFAULT 'PENDING',
    description         VARCHAR(512),
    created_at          TIMESTAMPTZ    NOT NULL,
    updated_at          TIMESTAMPTZ    NOT NULL,
    CONSTRAINT ledger_transactions_amount_positive
        CHECK (amount > 0),
    CONSTRAINT ledger_transactions_direction_check
        CHECK (direction IN ('CREDIT', 'DEBIT')),
    CONSTRAINT ledger_transactions_source_type_check
        CHECK (source_entity_type IN (
            'CONTRIBUTION', 'PAYOUT', 'LOAN_DISBURSEMENT', 'LOAN_REPAYMENT',
            'BILL_PAYMENT', 'PLATFORM_FEE', 'REFUND', 'MANUAL_ADJUSTMENT'
        )),
    CONSTRAINT ledger_transactions_status_check
        CHECK (status IN ('PENDING', 'POSTED', 'REVERSED', 'FAILED'))
);

-- Idempotency: a given Monnify reference can only appear once in the ledger.
CREATE UNIQUE INDEX ledger_transactions_monnify_ref_uk
    ON ledger_transactions (monnify_reference)
    WHERE monnify_reference IS NOT NULL;

CREATE INDEX ledger_transactions_source_idx ON ledger_transactions (source_entity_type, source_entity_id);
CREATE INDEX ledger_transactions_status_idx ON ledger_transactions (status);
CREATE INDEX ledger_transactions_created_idx ON ledger_transactions (created_at);
