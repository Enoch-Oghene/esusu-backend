-- =============================================================================
-- V5__contributions_and_payouts.sql
-- Contributions (money in) and payouts (money out).
--
-- Both tables enforce Monnify-reference idempotency via unique partial
-- indexes: the same reference cannot ever be used twice (spec §5, §6).
-- =============================================================================

-- -----------------------------------------------------------------------------
-- contributions
-- -----------------------------------------------------------------------------
CREATE TABLE contributions (
    id                             UUID           PRIMARY KEY,
    group_id                       UUID           NOT NULL,
    user_id                        UUID           NOT NULL,
    amount                         NUMERIC(19, 4) NOT NULL,
    due_date                       DATE           NOT NULL,
    paid_at                        TIMESTAMPTZ,
    status                         VARCHAR(16)    NOT NULL DEFAULT 'PENDING',
    monnify_transaction_reference  VARCHAR(255),
    payment_method                 VARCHAR(32),
    original_currency              VARCHAR(8),
    original_amount                NUMERIC(19, 4),
    fx_rate                        NUMERIC(19, 8),
    failure_reason                 VARCHAR(255),
    version                        BIGINT         NOT NULL DEFAULT 0,
    created_at                     TIMESTAMPTZ    NOT NULL,
    updated_at                     TIMESTAMPTZ    NOT NULL,
    CONSTRAINT contributions_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT contributions_user_fk
        FOREIGN KEY (user_id)  REFERENCES users  (id) ON DELETE RESTRICT,
    CONSTRAINT contributions_amount_positive
        CHECK (amount > 0),
    CONSTRAINT contributions_status_check
        CHECK (status IN ('PENDING', 'PAID', 'LATE', 'FAILED')),
    CONSTRAINT contributions_payment_method_check
        CHECK (payment_method IS NULL OR payment_method IN (
            'CHECKOUT', 'RESERVED_ACCOUNT', 'DIRECT_DEBIT', 'CARD_TOKEN',
            'INVOICE', 'PAYMENT_LINK', 'OFFLINE_CASH', 'INTERNATIONAL_CARD'
        )),
    CONSTRAINT contributions_international_consistency
        CHECK (
            (original_currency IS NULL AND original_amount IS NULL AND fx_rate IS NULL)
         OR (original_currency IS NOT NULL AND original_amount IS NOT NULL AND fx_rate IS NOT NULL)
        )
);

-- Idempotency anchor — the same Monnify reference cannot land on two contributions.
CREATE UNIQUE INDEX contributions_monnify_ref_uk
    ON contributions (monnify_transaction_reference)
    WHERE monnify_transaction_reference IS NOT NULL;

CREATE INDEX contributions_group_user_idx    ON contributions (group_id, user_id);
CREATE INDEX contributions_due_status_idx    ON contributions (due_date, status);
CREATE INDEX contributions_user_status_idx   ON contributions (user_id, status);

-- -----------------------------------------------------------------------------
-- payouts
-- -----------------------------------------------------------------------------
CREATE TABLE payouts (
    id                          UUID           PRIMARY KEY,
    group_id                    UUID           NOT NULL,
    recipient_user_id           UUID           NOT NULL,
    destination_account_id      UUID,
    amount                      NUMERIC(19, 4) NOT NULL,
    scheduled_date              DATE           NOT NULL,
    executed_at                 TIMESTAMPTZ,
    status                      VARCHAR(32)    NOT NULL DEFAULT 'SCHEDULED',
    method                      VARCHAR(16)    NOT NULL DEFAULT 'SINGLE_TRANSFER',
    monnify_transfer_reference  VARCHAR(255),
    paycode                     VARCHAR(64),
    requires_otp                BOOLEAN        NOT NULL DEFAULT FALSE,
    failure_code                VARCHAR(32),
    failure_reason              VARCHAR(512),
    approved_by_user_id         UUID,
    approved_at                 TIMESTAMPTZ,
    version                     BIGINT         NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ    NOT NULL,
    updated_at                  TIMESTAMPTZ    NOT NULL,
    CONSTRAINT payouts_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT payouts_recipient_fk
        FOREIGN KEY (recipient_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT payouts_destination_account_fk
        FOREIGN KEY (destination_account_id) REFERENCES bank_accounts (id) ON DELETE RESTRICT,
    CONSTRAINT payouts_approved_by_fk
        FOREIGN KEY (approved_by_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT payouts_amount_positive
        CHECK (amount > 0),
    CONSTRAINT payouts_status_check
        CHECK (status IN (
            'SCHEDULED', 'PROCESSING', 'PENDING_AUTHORIZATION',
            'COMPLETED', 'FAILED', 'REVERSED'
        )),
    CONSTRAINT payouts_method_check
        CHECK (method IN ('SINGLE_TRANSFER', 'BULK_TRANSFER', 'PAYCODE')),
    -- Paycode payouts don't need a bank account; bank-transfer payouts do.
    CONSTRAINT payouts_destination_required_for_transfer
        CHECK (
            method = 'PAYCODE'
         OR destination_account_id IS NOT NULL
        )
);

-- Idempotency anchor.
CREATE UNIQUE INDEX payouts_monnify_ref_uk
    ON payouts (monnify_transfer_reference)
    WHERE monnify_transfer_reference IS NOT NULL;

CREATE INDEX payouts_group_idx           ON payouts (group_id);
CREATE INDEX payouts_recipient_idx       ON payouts (recipient_user_id);
CREATE INDEX payouts_status_scheduled_idx ON payouts (status, scheduled_date);
