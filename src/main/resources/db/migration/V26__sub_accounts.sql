-- =============================================================================
-- V26__sub_accounts.sql
--
-- Cheat Sheet P7 — Transaction Splitting / SubAccounts. Ajo user story:
--   Some ajos carry a platform fee that routes to a specific account
--   automatically. Others are structured with multiple beneficiaries
--   (an admin fee + main pot). Monnify sub-accounts handle this: every
--   transaction carries an incomeSplitConfig that Monnify uses to
--   route portions of the payment.
--
-- This table tracks the sub-accounts we've registered with Monnify.
-- The actual split config on individual transactions is a per-payment
-- concern that a future phase can wire onto Contributions / Payment
-- Links via `incomeSplitConfig` on the Init Transaction body.
-- =============================================================================

CREATE TABLE sub_accounts (
    id                          UUID           PRIMARY KEY,

    -- Owner. Either a group (group-wide fee split) or a user (personal
    -- sub-account, e.g. a member's own payout target).
    group_id                    UUID,
    user_id                     UUID,

    -- Monnify's canonical identifier for this sub-account.
    monnify_sub_account_code    VARCHAR(64)    NOT NULL,

    -- Human label the caller supplies for their own reference — not
    -- sent to Monnify.
    label                       VARCHAR(100),

    -- Bank details for display + reconciliation.
    bank_code                   VARCHAR(16)    NOT NULL,
    account_number              VARCHAR(20)    NOT NULL,
    account_name                VARCHAR(100),
    bank_name                   VARCHAR(100),
    email                       VARCHAR(255),

    -- Optional default percentage — used when a payment doesn't specify
    -- a per-transaction split.
    default_split_percentage    NUMERIC(5, 2),

    status                      VARCHAR(16)    NOT NULL DEFAULT 'ACTIVE',
    deleted_at                  TIMESTAMPTZ,

    version                     BIGINT         NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ    NOT NULL,
    updated_at                  TIMESTAMPTZ    NOT NULL,

    CONSTRAINT sa_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT sa_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT sa_owner_xor
        CHECK ((group_id IS NULL) <> (user_id IS NULL)),
    CONSTRAINT sa_status_check
        CHECK (status IN ('ACTIVE', 'DELETED')),
    CONSTRAINT sa_split_percentage_range
        CHECK (default_split_percentage IS NULL
               OR (default_split_percentage >= 0 AND default_split_percentage <= 100))
);

-- The Monnify code is our idempotency anchor.
CREATE UNIQUE INDEX sa_monnify_code_uk ON sub_accounts (monnify_sub_account_code)
    WHERE deleted_at IS NULL;

CREATE INDEX sa_group_idx ON sub_accounts (group_id) WHERE deleted_at IS NULL AND group_id IS NOT NULL;
CREATE INDEX sa_user_idx  ON sub_accounts (user_id)  WHERE deleted_at IS NULL AND user_id  IS NOT NULL;
