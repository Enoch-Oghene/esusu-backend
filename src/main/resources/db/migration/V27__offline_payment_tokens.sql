-- =============================================================================
-- V27__offline_payment_tokens.sql
--
-- Cheat Sheet P8 — Offline Pay-ins with Payer Verification. Ajo user story:
--   A cash-only member (or diaspora relative sending cash on behalf) walks
--   into any Moniepoint agent with (a) our merchant's productCode, and
--   (b) a short paymentRecipientId we generated for that member. The
--   agent's terminal calls OUR payer-verification endpoint with those
--   two fields — we look up the token here, return the member's name +
--   the amount owed, and the agent collects the cash. Monnify then
--   webhooks us a SUCCESSFUL_TRANSACTION with product.type =
--   "OFFLINE_PAYMENT_AGENT" so we can credit the group wallet.
--
-- Offline Products themselves (Fixed / Variable / Invoice) are configured
-- on the Monnify dashboard, not via API — we just track the codes here
-- and store the recipient tokens.
-- =============================================================================

CREATE TABLE offline_payment_tokens (
    id                          UUID           PRIMARY KEY,

    -- The member the token belongs to.
    user_id                     UUID           NOT NULL,

    -- Optional group context — set when the token is for a specific
    -- ajo contribution. Nullable so a token can also be used for
    -- ad-hoc top-ups.
    group_id                    UUID,

    -- What the merchant's Offline Product looks like on Monnify. Set
    -- once at issue time from config (ESUSU_MONNIFY_OFFLINE_PRODUCT_CODE)
    -- so future dashboard-side changes don't break historical tokens.
    monnify_product_code        VARCHAR(64)    NOT NULL,

    -- The recipient ID we hand to the payer. Short + human-shareable
    -- (upper-case alphanumerics) — this is what the payer tells the
    -- agent, and what Monnify sends us on the verify callback.
    payment_recipient_id        VARCHAR(32)    NOT NULL,

    -- Human name we return to Monnify on the verify callback (shown
    -- on the agent's screen so they can confirm the payer).
    payment_recipient_description VARCHAR(255) NOT NULL,

    -- The amount the token is for. Nullable when the Monnify Offline
    -- Product is Variable (payer chooses). Fixed products carry an
    -- amount here that the verify response returns to the agent.
    amount                      NUMERIC(19, 4),

    -- Lifecycle: PENDING → CONSUMED (agent completed the payment) →
    --                   or EXPIRED (past expiry) or CANCELLED (member killed it).
    status                      VARCHAR(16)    NOT NULL DEFAULT 'PENDING',

    -- Some tokens are single-use, some are reusable (e.g. a
    -- Variable-product token that a member can top up against
    -- multiple times). Encoded here so the verify callback can
    -- respond differently.
    reusable                    BOOLEAN        NOT NULL DEFAULT FALSE,

    expiry_date                 TIMESTAMPTZ,
    consumed_at                 TIMESTAMPTZ,
    -- Reference of the Monnify transaction that consumed the token
    -- (populated via the SUCCESSFUL_TRANSACTION webhook downstream).
    consumed_txn_reference      VARCHAR(255),

    version                     BIGINT         NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ    NOT NULL,
    updated_at                  TIMESTAMPTZ    NOT NULL,

    CONSTRAINT opt_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT opt_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT opt_amount_positive
        CHECK (amount IS NULL OR amount > 0),
    CONSTRAINT opt_status_check
        CHECK (status IN ('PENDING', 'CONSUMED', 'EXPIRED', 'CANCELLED'))
);

-- Composite unique index — one Monnify product code + recipient id
-- pair is unique. The verify callback looks up by this composite.
CREATE UNIQUE INDEX opt_product_recipient_uk
    ON offline_payment_tokens (monnify_product_code, payment_recipient_id);

CREATE INDEX opt_user_status_idx  ON offline_payment_tokens (user_id, status);
CREATE INDEX opt_group_status_idx ON offline_payment_tokens (group_id, status)
    WHERE group_id IS NOT NULL;
