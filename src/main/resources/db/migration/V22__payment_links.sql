-- =============================================================================
-- V22__payment_links.sql
--
-- Cheat Sheet P4 — Payment Links. Ajo user story:
--   Group admin generates a shareable pay-link (e.g. sent via WhatsApp to
--   a family member without the Esusu app). The recipient opens the link
--   in any browser, hits "Pay now", and lands on Monnify's hosted
--   checkout. The payment credits the group's collection wallet via the
--   same webhook path that ordinary contributions use.
--
-- IMPLEMENTATION NOTE: Monnify's documented Payment Links product is
-- dashboard-only — no create-link API is published. This table
-- implements the *ajo* pay-link feature as an in-house domain construct
-- layered on the standard Monnify Checkout (Init Transaction) API. When
-- a payer visits `/pay/{public_slug}`, the backend initializes a fresh
-- Monnify checkout for the amount specified on the link and 302's the
-- browser to Monnify. Multiple payers can use the same link (each pay
-- attempt gets its own `payment_reference` on Monnify's side).
-- =============================================================================

CREATE TABLE payment_links (
    id                       UUID           PRIMARY KEY,

    group_id                 UUID           NOT NULL,
    created_by_user_id       UUID           NOT NULL,

    -- Short, URL-safe unique slug the payer opens. Prefixed elsewhere
    -- (e.g. "esusu-pl-8Ry7z" so a URL is "https://.../pay/esusu-pl-8Ry7z").
    public_slug              VARCHAR(64)    NOT NULL,

    -- Fixed amount for the link. If NULL, the payer picks their own
    -- amount at pay time — Monnify's checkout accepts a per-tx amount
    -- from us regardless of whether the link fixed it.
    amount                   NUMERIC(19, 4),

    description              VARCHAR(255),

    status                   VARCHAR(16)    NOT NULL DEFAULT 'ACTIVE',

    expiry_date              TIMESTAMPTZ,

    -- How many successful payments have hit this link. Bumped by the
    -- webhook handler (future phase) or the diagnostic path.
    payment_count            INT            NOT NULL DEFAULT 0,
    total_collected          NUMERIC(19, 4) NOT NULL DEFAULT 0,

    cancelled_at             TIMESTAMPTZ,

    version                  BIGINT         NOT NULL DEFAULT 0,
    created_at               TIMESTAMPTZ    NOT NULL,
    updated_at               TIMESTAMPTZ    NOT NULL,

    CONSTRAINT pl_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT pl_creator_fk
        FOREIGN KEY (created_by_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT pl_amount_positive
        CHECK (amount IS NULL OR amount > 0),
    CONSTRAINT pl_status_check
        CHECK (status IN ('ACTIVE', 'EXPIRED', 'CANCELLED'))
);

CREATE UNIQUE INDEX pl_public_slug_uk ON payment_links (public_slug);
CREATE INDEX pl_group_status_idx     ON payment_links (group_id, status);
