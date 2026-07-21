-- =============================================================================
-- V2__identity.sql
-- Identity domain: users and their linked bank accounts.
--
-- BVN/NIN are stored plaintext here — the field-level AttributeConverter
-- encryption lands in Phase 11 (spec §12). The columns are already TEXT
-- so ciphertext (typically longer than the plaintext) will fit without a
-- schema change.
-- =============================================================================

-- Extension used by future migrations for gen_random_uuid() safety-net defaults.
-- pgcrypto is bundled with Postgres — no extra install needed.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- -----------------------------------------------------------------------------
-- users
-- -----------------------------------------------------------------------------
CREATE TABLE users (
    id               UUID         PRIMARY KEY,
    phone            VARCHAR(32)  NOT NULL,
    email            VARCHAR(255),
    password_hash    VARCHAR(255),
    kyc_tier         VARCHAR(16)  NOT NULL DEFAULT 'TIER_0',
    bvn              TEXT,
    nin              TEXT,
    trust_score      INTEGER      NOT NULL DEFAULT 0,
    is_verified      BOOLEAN      NOT NULL DEFAULT FALSE,
    device_id        VARCHAR(255),
    status           VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT users_kyc_tier_check
        CHECK (kyc_tier IN ('TIER_0', 'TIER_1', 'TIER_2', 'TIER_3')),
    CONSTRAINT users_status_check
        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DELETED'))
);

CREATE UNIQUE INDEX users_phone_uk ON users (phone);
CREATE UNIQUE INDEX users_email_uk ON users (email) WHERE email IS NOT NULL;
CREATE INDEX users_status_idx ON users (status);
CREATE INDEX users_kyc_tier_idx ON users (kyc_tier);

-- -----------------------------------------------------------------------------
-- bank_accounts
-- -----------------------------------------------------------------------------
CREATE TABLE bank_accounts (
    id               UUID         PRIMARY KEY,
    user_id          UUID         NOT NULL,
    bank_code        VARCHAR(16)  NOT NULL,
    bank_name        VARCHAR(255) NOT NULL,
    account_number   VARCHAR(32)  NOT NULL,
    account_name     VARCHAR(255) NOT NULL,
    is_default       BOOLEAN      NOT NULL DEFAULT FALSE,
    verified_at      TIMESTAMPTZ,
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT bank_accounts_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT
);

-- Prevent the same user from adding the same account at the same bank twice.
CREATE UNIQUE INDEX bank_accounts_user_bank_account_uk
    ON bank_accounts (user_id, bank_code, account_number);

-- Only one default per user, enforced at the DB level.
CREATE UNIQUE INDEX bank_accounts_one_default_per_user_uk
    ON bank_accounts (user_id) WHERE is_default = TRUE;

CREATE INDEX bank_accounts_user_id_idx ON bank_accounts (user_id);
