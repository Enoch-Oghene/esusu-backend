-- =============================================================================
-- V18__phase_11_security_hardening.sql
-- Phase 11: Security hardening + rate limiting.
--
-- Changes in this migration:
--
--   1. users: add role column (USER / ADMIN) so admin endpoints can be
--      gated by a real authority instead of the Phase 10 KYC_TIER_2
--      placeholder. Defaults to USER for every existing row.
--
--   2. users: add transaction_pin_hash column (BCrypt) for the Phase 11
--      transaction PIN. Nullable because it's not required until the
--      user tries a payout / loan action; the annotation-driven aspect
--      returns 428 (Precondition Required) if the caller has no PIN set.
--
--   3. users: add last_seen_ip and last_seen_at columns for basic
--      session-context audit. Not gated on device binding but useful
--      to have alongside device_id (which is Phase 3 pre-work).
--
--   4. users: no schema change for bvn / nin — the columns are already
--      TEXT (V2), which comfortably fits the "v1:<b64iv>:<b64ct>"
--      envelope written by EncryptedStringConverter. Backward-compat:
--      the converter reads plaintext-looking values as-is (see the
--      class Javadoc) so pre-Phase-11 test data keeps working; new
--      writes are always encrypted.
--
--   5. Note on gap: V16 was never used (allocated during Phase 10
--      planning and rolled into V17). Flyway orders lexicographically,
--      not sequentially, so the gap is inert.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. users.role
-- -----------------------------------------------------------------------------
ALTER TABLE users
    ADD COLUMN role VARCHAR(16) NOT NULL DEFAULT 'USER';

ALTER TABLE users
    ADD CONSTRAINT users_role_check CHECK (role IN ('USER', 'ADMIN'));

-- Small index so hasRole('ADMIN') scans (rare — admin login only) are cheap
-- even if the user table grows. Partial to keep index tight.
CREATE INDEX users_role_admin_idx
    ON users (role)
    WHERE role = 'ADMIN';

-- -----------------------------------------------------------------------------
-- 2. users.transaction_pin_hash
-- -----------------------------------------------------------------------------
ALTER TABLE users
    ADD COLUMN transaction_pin_hash VARCHAR(255);

-- -----------------------------------------------------------------------------
-- 3. users.last_seen_ip / last_seen_at
-- -----------------------------------------------------------------------------
ALTER TABLE users
    ADD COLUMN last_seen_ip VARCHAR(64);

ALTER TABLE users
    ADD COLUMN last_seen_at TIMESTAMPTZ;
