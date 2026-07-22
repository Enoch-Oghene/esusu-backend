-- =============================================================================
-- V19__bill_payments_group_and_source.sql
-- Cheat Sheet P1 (Bills Payment) — ajo user story requires two payment sources:
--
--   1. GROUP_WALLET  — group admin pays a member's utility as a rotation
--                       benefit; requires KYC_TIER_2 (same gate as payouts).
--   2. PERSONAL_WALLET — a member pays their own utility from their
--                       personal wallet; requires KYC_TIER_1.
--
-- V8 (Phase 8's Bill Payments migration) only tracked `user_id` — the payer
-- of record. This migration extends the row so we can also record which
-- wallet was debited and (for GROUP_WALLET flows) which group funded it.
-- Both columns are NULLable and non-breaking: existing rows retroactively
-- default to PERSONAL_WALLET.
-- =============================================================================

ALTER TABLE bill_payments
    ADD COLUMN group_id       UUID           NULL,
    ADD COLUMN payment_source VARCHAR(16)    NOT NULL DEFAULT 'PERSONAL_WALLET',
    ADD COLUMN vend_reference VARCHAR(64)    NULL,
    ADD COLUMN validation_reference VARCHAR(128) NULL;

ALTER TABLE bill_payments
    ADD CONSTRAINT bill_payments_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT;

ALTER TABLE bill_payments
    ADD CONSTRAINT bill_payments_payment_source_check
        CHECK (payment_source IN ('PERSONAL_WALLET', 'GROUP_WALLET'));

-- If payment_source = GROUP_WALLET, group_id must be present. If
-- PERSONAL_WALLET, group_id must be null. Enforced in one DB constraint
-- instead of relying on service-layer discipline.
ALTER TABLE bill_payments
    ADD CONSTRAINT bill_payments_source_group_consistency_check
        CHECK (
            (payment_source = 'GROUP_WALLET'     AND group_id IS NOT NULL) OR
            (payment_source = 'PERSONAL_WALLET'  AND group_id IS NULL)
        );

-- Our merchant-supplied idempotency key on Monnify's vend endpoint. Unique
-- partial index so retries with the same vend_reference are safe.
CREATE UNIQUE INDEX bill_payments_vend_ref_uk
    ON bill_payments (vend_reference)
    WHERE vend_reference IS NOT NULL;

CREATE INDEX bill_payments_group_status_idx
    ON bill_payments (group_id, status)
    WHERE group_id IS NOT NULL;
