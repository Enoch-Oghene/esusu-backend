-- =============================================================================
-- V10__webhook_events.sql
-- Every inbound Monnify webhook, including duplicates and invalid ones (§10).
--
-- Persistence order matters: rows land here BEFORE any business logic
-- runs, giving us a replayable audit trail even on downstream crashes.
-- =============================================================================

CREATE TABLE webhook_events (
    id                 UUID         PRIMARY KEY,
    event_type         VARCHAR(64)  NOT NULL,
    event_reference    VARCHAR(255),
    raw_payload        TEXT         NOT NULL,
    signature          VARCHAR(512),
    signature_valid    BOOLEAN      NOT NULL DEFAULT FALSE,
    source_ip          VARCHAR(64),
    processing_status  VARCHAR(32)  NOT NULL DEFAULT 'RECEIVED',
    processed_at       TIMESTAMPTZ,
    processing_error   VARCHAR(2048),
    attempt_count      INTEGER      NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT webhook_events_processing_status_check
        CHECK (processing_status IN (
            'RECEIVED', 'QUEUED', 'PROCESSED', 'DUPLICATE',
            'INVALID_SIGNATURE', 'FAILED'
        )),
    CONSTRAINT webhook_events_attempt_non_negative
        CHECK (attempt_count >= 0)
);

-- Idempotency lookup key: same (type, reference) landing twice → DUPLICATE.
-- Signature-invalid rows are always persisted but usually have no reference
-- (payload may not be trustworthy) — hence the partial index.
CREATE UNIQUE INDEX webhook_events_type_ref_uk
    ON webhook_events (event_type, event_reference)
    WHERE event_reference IS NOT NULL AND signature_valid = TRUE;

CREATE INDEX webhook_events_status_created_idx
    ON webhook_events (processing_status, created_at);

CREATE INDEX webhook_events_event_type_idx
    ON webhook_events (event_type);
