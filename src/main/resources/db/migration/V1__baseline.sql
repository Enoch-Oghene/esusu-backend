-- =============================================================================
-- V1__baseline.sql
-- Phase 0 baseline: intentionally empty.
--
-- Flyway is wired and runs on boot, but there are no tables yet. The real
-- schema — users, groups, contributions, payouts, wallets, loans, bills,
-- transaction ledger, webhook events, audit log — lands in Phase 1 as
-- V2__initial_schema.sql (and subsequent Vn migrations per domain area).
--
-- Do NOT add tables to this file. Add a new V2__*.sql instead. Migrations
-- are append-only once merged.
-- =============================================================================

-- No-op statement so Flyway records this migration as applied.
SELECT 1;
