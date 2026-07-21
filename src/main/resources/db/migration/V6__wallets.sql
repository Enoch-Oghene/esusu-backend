-- =============================================================================
-- V6__wallets.sql
-- Mirrors of Monnify wallets. Monnify is source of truth; this is a
-- reconciled cache (§7). Nightly reconciliation job compares this table
-- against Monnify's wallet statement API and flags discrepancies for
-- manual review — never auto-corrects.
-- =============================================================================

CREATE TABLE wallets (
    id                        UUID           PRIMARY KEY,
    user_id                   UUID,
    group_id                  UUID,
    monnify_wallet_reference  VARCHAR(255)   NOT NULL,
    balance                   NUMERIC(19, 4) NOT NULL DEFAULT 0,
    available_balance         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    last_synced_at            TIMESTAMPTZ,
    version                   BIGINT         NOT NULL DEFAULT 0,
    created_at                TIMESTAMPTZ    NOT NULL,
    updated_at                TIMESTAMPTZ    NOT NULL,
    CONSTRAINT wallets_user_fk
        FOREIGN KEY (user_id)  REFERENCES users  (id) ON DELETE RESTRICT,
    CONSTRAINT wallets_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT wallets_owner_xor
        CHECK (
            (user_id IS NOT NULL AND group_id IS NULL)
         OR (user_id IS NULL AND group_id IS NOT NULL)
        ),
    -- Available cannot exceed total; both must be non-negative.
    CONSTRAINT wallets_balance_non_negative
        CHECK (balance >= 0 AND available_balance >= 0),
    CONSTRAINT wallets_available_le_balance
        CHECK (available_balance <= balance)
);

CREATE UNIQUE INDEX wallets_monnify_ref_uk
    ON wallets (monnify_wallet_reference);

-- Each owner has at most one wallet.
CREATE UNIQUE INDEX wallets_user_uk
    ON wallets (user_id) WHERE user_id IS NOT NULL;

CREATE UNIQUE INDEX wallets_group_uk
    ON wallets (group_id) WHERE group_id IS NOT NULL;
