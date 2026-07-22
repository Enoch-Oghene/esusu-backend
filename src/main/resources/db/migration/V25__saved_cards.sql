-- =============================================================================
-- V25__saved_cards.sql
--
-- Cheat Sheet P6 — Card Tokenization. Ajo user story:
--   After a member's first CHECKOUT contribution, Monnify's response
--   includes a reusable card token. We persist that token here so the
--   member can pay subsequent contributions in one tap ("charge my
--   saved card") without re-entering card details.
--
-- Monnify returns cardDetails.cardToken looking like
-- "MNFY_6A9DAD234B3E4E3C965B8F1D7BA8E0DE". We never store the full PAN,
-- expiry, or CVV — only the token + last4 + card_type for display.
-- =============================================================================

CREATE TABLE saved_cards (
    id                          UUID           PRIMARY KEY,
    user_id                     UUID           NOT NULL,

    -- Monnify's token — the ONLY thing needed to charge the card again.
    monnify_card_token          VARCHAR(255)   NOT NULL,

    -- Display metadata, safe to persist.
    last4                       VARCHAR(4)     NOT NULL,
    card_type                   VARCHAR(32),
    bank_name                   VARCHAR(100),
    holder_name                 VARCHAR(100),

    -- Optional expiry (some Monnify responses include it; some don't).
    exp_month                   VARCHAR(2),
    exp_year                    VARCHAR(4),

    -- Which txn originally produced this token — for audit / dispute.
    source_transaction_reference VARCHAR(255),

    -- Only one default per user (partial unique index below).
    is_default                  BOOLEAN        NOT NULL DEFAULT FALSE,
    -- Soft-delete: charged tokens shouldn't fully disappear because
    -- an already-authorized recurring pull might still be inflight.
    deleted_at                  TIMESTAMPTZ,

    version                     BIGINT         NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ    NOT NULL,
    updated_at                  TIMESTAMPTZ    NOT NULL,

    CONSTRAINT sc_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT
);

-- One user can save many cards but only one is the default at a time.
CREATE UNIQUE INDEX sc_user_default_uk
    ON saved_cards (user_id)
    WHERE is_default AND deleted_at IS NULL;

-- Prevent duplicate token rows per user.
CREATE UNIQUE INDEX sc_user_token_uk
    ON saved_cards (user_id, monnify_card_token)
    WHERE deleted_at IS NULL;

CREATE INDEX sc_user_idx ON saved_cards (user_id) WHERE deleted_at IS NULL;
