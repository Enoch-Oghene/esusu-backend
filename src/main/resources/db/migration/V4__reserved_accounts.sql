-- =============================================================================
-- V4__reserved_accounts.sql
-- Monnify Reserved Accounts for collection.
--
-- Each row is owned by exactly one of a user or a group — enforced by
-- a CHECK constraint. Users get PERSONAL reserved accounts on signup;
-- groups get GROUP reserved accounts on creation (spec §5).
-- =============================================================================

CREATE TABLE reserved_accounts (
    id                        UUID         PRIMARY KEY,
    user_id                   UUID,
    group_id                  UUID,
    monnify_account_reference VARCHAR(255) NOT NULL,
    account_number            VARCHAR(32)  NOT NULL,
    bank_name                 VARCHAR(255) NOT NULL,
    account_type              VARCHAR(16)  NOT NULL,
    status                    VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    version                   BIGINT       NOT NULL DEFAULT 0,
    created_at                TIMESTAMPTZ  NOT NULL,
    updated_at                TIMESTAMPTZ  NOT NULL,
    CONSTRAINT reserved_accounts_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT reserved_accounts_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT reserved_accounts_owner_xor
        CHECK (
            (user_id IS NOT NULL AND group_id IS NULL)
         OR (user_id IS NULL AND group_id IS NOT NULL)
        ),
    CONSTRAINT reserved_accounts_account_type_check
        CHECK (account_type IN ('PERSONAL', 'GROUP')),
    CONSTRAINT reserved_accounts_status_check
        CHECK (status IN ('ACTIVE', 'INACTIVE', 'REVOKED')),
    CONSTRAINT reserved_accounts_type_matches_owner
        CHECK (
            (account_type = 'PERSONAL' AND user_id  IS NOT NULL)
         OR (account_type = 'GROUP'    AND group_id IS NOT NULL)
        )
);

CREATE UNIQUE INDEX reserved_accounts_monnify_ref_uk
    ON reserved_accounts (monnify_account_reference);

-- A user or group has at most one active reserved account at a time.
-- Users/groups CAN have historical REVOKED accounts alongside a new ACTIVE one.
CREATE UNIQUE INDEX reserved_accounts_one_active_per_user_uk
    ON reserved_accounts (user_id) WHERE user_id IS NOT NULL AND status = 'ACTIVE';

CREATE UNIQUE INDEX reserved_accounts_one_active_per_group_uk
    ON reserved_accounts (group_id) WHERE group_id IS NOT NULL AND status = 'ACTIVE';

CREATE INDEX reserved_accounts_account_number_idx ON reserved_accounts (account_number);
