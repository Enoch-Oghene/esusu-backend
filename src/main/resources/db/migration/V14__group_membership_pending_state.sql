-- =============================================================================
-- V14__group_membership_pending_state.sql
--
-- Phase 4 (Groups) introduces the join-approval flow: a user requests to
-- join a group, entering the PENDING state, and the group creator approves
-- them into ACTIVE. The V3 baseline's CHECK constraint pre-dated this
-- design decision and permits only ACTIVE / EXITED / DEFAULTED.
--
-- We drop and re-add the constraint rather than trying to modify it in
-- place — Postgres CHECK constraints are immutable.
-- =============================================================================

ALTER TABLE group_memberships
    DROP CONSTRAINT group_memberships_status_check;

ALTER TABLE group_memberships
    ADD CONSTRAINT group_memberships_status_check
    CHECK (status IN ('PENDING', 'ACTIVE', 'EXITED', 'DEFAULTED'));

-- No data migration needed: no rows exist yet in any environment.
-- The membership DEFAULT of 'ACTIVE' stays the same at the DB level;
-- Java-side, the JPA entity now defaults joins to PENDING because that
-- is what business flows expect. The DB default only matters for
-- direct SQL inserts, which we don't do outside seed / test scripts.
