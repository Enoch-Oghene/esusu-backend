-- =============================================================================
-- V21__invoices.sql
--
-- Cheat Sheet P3 — Invoice API. Ajo user story:
--   The group admin (creator) sends an ad-hoc contribution request with a
--   custom amount and expiry to a specific member (typically a late-payer,
--   but also useful for one-off collections like a group event fee). The
--   member gets a Monnify-hosted invoice URL that accepts card / transfer /
--   USSD until the expiry date, and a dedicated virtual account they can
--   bank-transfer to instead.
--
-- Invoices are strictly group-scoped — every invoice belongs to a group
-- and targets one of its members. When the invoice is paid, downstream
-- webhook / diagnostic transitions it to PAID and (in a future phase)
-- creates a matching Contribution row so the group's contribution
-- schedule benefits from the payment.
-- =============================================================================

CREATE TABLE invoices (
    id                       UUID           PRIMARY KEY,

    -- Which group this invoice belongs to.
    group_id                 UUID           NOT NULL,
    -- The member the invoice is addressed to.
    recipient_user_id        UUID           NOT NULL,
    -- The group admin who issued it (usually the group creator).
    issued_by_user_id        UUID           NOT NULL,

    -- Our merchant-supplied unique reference on Monnify's create call.
    invoice_reference        VARCHAR(64)    NOT NULL,

    amount                   NUMERIC(19, 4) NOT NULL,
    description              VARCHAR(255),

    status                   VARCHAR(32)    NOT NULL DEFAULT 'PENDING',

    -- Monnify-hosted checkout page for card / USSD / transfer entry.
    checkout_url             VARCHAR(1024),

    -- Dedicated virtual account Monnify provisions on invoice create;
    -- the member can bank-transfer directly to it instead of using the
    -- hosted checkout.
    bank_account_number      VARCHAR(20),
    bank_account_name        VARCHAR(255),
    bank_name                VARCHAR(64),
    bank_code                VARCHAR(16),

    -- Expiry the caller sets. Monnify allows up to 6 months out.
    expiry_date              TIMESTAMPTZ    NOT NULL,

    -- Populated when the invoice transitions to PAID (via webhook / diagnostic).
    paid_at                  TIMESTAMPTZ,
    cancelled_at             TIMESTAMPTZ,

    failure_reason           VARCHAR(512),

    version                  BIGINT         NOT NULL DEFAULT 0,
    created_at               TIMESTAMPTZ    NOT NULL,
    updated_at               TIMESTAMPTZ    NOT NULL,

    CONSTRAINT inv_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT inv_recipient_fk
        FOREIGN KEY (recipient_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT inv_issued_by_fk
        FOREIGN KEY (issued_by_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT inv_amount_positive
        CHECK (amount > 0),
    CONSTRAINT inv_status_check
        CHECK (status IN ('PENDING', 'PAID', 'EXPIRED', 'CANCELLED', 'FAILED'))
);

-- Our merchant reference is the idempotency anchor on create.
CREATE UNIQUE INDEX inv_invoice_ref_uk ON invoices (invoice_reference);

CREATE INDEX inv_recipient_status_idx ON invoices (recipient_user_id, status);
CREATE INDEX inv_group_status_idx     ON invoices (group_id, status);
