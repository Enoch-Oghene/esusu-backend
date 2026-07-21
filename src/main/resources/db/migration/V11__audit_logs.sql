-- =============================================================================
-- V11__audit_logs.sql
-- Immutable audit trail of every state-changing action (§12).
--
-- Append-only: no version column. actor_id is nullable so system-initiated
-- events (scheduled jobs, webhook handlers, reconciliation) can log without
-- a synthetic "system user" placeholder.
--
-- entity_id is polymorphic and therefore has NO foreign key — the target
-- table varies with entity_type. Enforcing referential integrity across the
-- union of every audited table would over-constrain the log.
--
-- Populated by a Spring AOP aspect that lands in Phase 11; the table is
-- created now so migrations, indexes, and downstream services can already
-- assume it exists.
-- =============================================================================

CREATE TABLE audit_logs (
    id           UUID         PRIMARY KEY,
    actor_id     UUID,
    action       VARCHAR(128) NOT NULL,
    entity_type  VARCHAR(64)  NOT NULL,
    entity_id    UUID         NOT NULL,
    metadata     TEXT,
    ip_address   VARCHAR(64),
    user_agent   VARCHAR(512),
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT audit_logs_actor_fk
        FOREIGN KEY (actor_id) REFERENCES users (id) ON DELETE RESTRICT
);

-- "Who did what, when?" — the classic per-actor timeline query.
CREATE INDEX audit_logs_actor_created_idx
    ON audit_logs (actor_id, created_at);

-- "What happened to this entity?" — needed by admin review UIs.
CREATE INDEX audit_logs_entity_idx
    ON audit_logs (entity_type, entity_id);

-- Broad time-range queries for compliance reports.
CREATE INDEX audit_logs_created_idx
    ON audit_logs (created_at);
