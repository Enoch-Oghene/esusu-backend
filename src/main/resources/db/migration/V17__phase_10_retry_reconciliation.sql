-- =============================================================================
-- V17__phase_10_retry_reconciliation.sql
-- Phase 10: Retry orchestration + reconciliation pipeline.
--
-- Changes in this migration:
--
--   1. webhook_events: add DEAD_LETTER to processing_status enum and add
--      next_attempt_at TIMESTAMPTZ column for per-row exponential backoff
--      during scheduled re-drive. Index on (processing_status,
--      next_attempt_at) accelerates the retry-scan query.
--
--   2. loans: add DISBURSEMENT_REVERSED to the status enum so a reversed
--      Monnify disbursement can be recorded distinctly from a straight
--      cancellation (the money moved and moved back — different audit
--      story than a loan that was never disbursed).
--
--   3. contributions: add REFUNDED to the status enum so a chargeback
--      from Monnify can be recorded distinctly from a payment that
--      failed at origination.
--
--   4. trust_score_events: add CONTRIBUTION_CHARGEBACK to the event_type
--      enum so a chargeback fires a stronger negative signal than
--      LATE_PAYMENT but less severe than a full loan DEFAULT.
--
--   5. Create reconciliation_runs and reconciliation_findings tables for
--      the nightly reconciliation job (spec section 12). Findings are
--      recorded, NEVER auto-corrected — spec says "flag mismatches for
--      manual review."
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. webhook_events: DEAD_LETTER status + next_attempt_at column
-- -----------------------------------------------------------------------------
ALTER TABLE webhook_events
    DROP CONSTRAINT webhook_events_processing_status_check;
ALTER TABLE webhook_events
    ADD CONSTRAINT webhook_events_processing_status_check
        CHECK (processing_status IN (
            'RECEIVED', 'QUEUED', 'PROCESSED', 'DUPLICATE',
            'INVALID_SIGNATURE', 'FAILED', 'DEAD_LETTER'
        ));

ALTER TABLE webhook_events
    ADD COLUMN next_attempt_at TIMESTAMPTZ NULL;

-- Retry-scan index: "give me rows that are RECEIVED or FAILED with a
-- next_attempt_at that has arrived (or is null = attempt immediately),
-- ordered by created_at." Partial to keep the index tight.
CREATE INDEX webhook_events_retry_idx
    ON webhook_events (next_attempt_at, created_at)
    WHERE processing_status IN ('RECEIVED', 'FAILED');

-- -----------------------------------------------------------------------------
-- 2. loans: DISBURSEMENT_REVERSED status
-- -----------------------------------------------------------------------------
ALTER TABLE loans
    DROP CONSTRAINT loans_status_check;
ALTER TABLE loans
    ADD CONSTRAINT loans_status_check CHECK (status IN (
        'PENDING_APPROVAL', 'APPROVED', 'DISBURSED', 'REPAYING',
        'REPAID', 'DEFAULTED', 'REJECTED', 'CANCELLED',
        'DISBURSEMENT_REVERSED'
    ));

-- -----------------------------------------------------------------------------
-- 3. contributions: REFUNDED status
-- -----------------------------------------------------------------------------
ALTER TABLE contributions
    DROP CONSTRAINT contributions_status_check;
ALTER TABLE contributions
    ADD CONSTRAINT contributions_status_check CHECK (status IN (
        'PENDING', 'PAID', 'LATE', 'FAILED', 'REFUNDED'
    ));

-- -----------------------------------------------------------------------------
-- 4. trust_score_events: CONTRIBUTION_CHARGEBACK event type
-- -----------------------------------------------------------------------------
ALTER TABLE trust_score_events
    DROP CONSTRAINT trust_score_events_type_check;
ALTER TABLE trust_score_events
    ADD CONSTRAINT trust_score_events_type_check CHECK (event_type IN (
        'ON_TIME_PAYMENT', 'LATE_PAYMENT', 'DEFAULT', 'LOAN_REPAID',
        'CONTRIBUTION_MISSED', 'LOAN_APPROVED', 'MANUAL_ADJUSTMENT',
        'CONTRIBUTION_CHARGEBACK'
    ));

-- -----------------------------------------------------------------------------
-- 5. reconciliation_runs
--    One row per invocation of the reconciliation job. Header table so
--    admin listings ("show me last 30 runs") don't have to aggregate the
--    findings table.
-- -----------------------------------------------------------------------------
CREATE TABLE reconciliation_runs (
    id                   UUID          PRIMARY KEY,
    started_at           TIMESTAMPTZ   NOT NULL,
    completed_at         TIMESTAMPTZ,
    window_start         TIMESTAMPTZ   NOT NULL,
    window_end           TIMESTAMPTZ   NOT NULL,
    status               VARCHAR(16)   NOT NULL DEFAULT 'RUNNING',
    contributions_checked INTEGER      NOT NULL DEFAULT 0,
    payouts_checked      INTEGER       NOT NULL DEFAULT 0,
    loans_checked        INTEGER       NOT NULL DEFAULT 0,
    findings_count       INTEGER       NOT NULL DEFAULT 0,
    error_message        VARCHAR(2048),
    created_at           TIMESTAMPTZ   NOT NULL,
    updated_at           TIMESTAMPTZ   NOT NULL,
    CONSTRAINT reconciliation_runs_status_check
        CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX reconciliation_runs_started_idx
    ON reconciliation_runs (started_at DESC);

-- -----------------------------------------------------------------------------
-- 6. reconciliation_findings
--    One row per discrepancy discovered. NEVER auto-corrected — a human
--    resolves each via the admin API, which stamps resolved_at + note.
--
--    entity_id is polymorphic (points at a contribution / payout / loan)
--    and therefore has no FK — the same rationale as ledger_transactions
--    and trust_score_events. entity_type discriminates.
-- -----------------------------------------------------------------------------
CREATE TABLE reconciliation_findings (
    id               UUID          PRIMARY KEY,
    run_id           UUID          NOT NULL,
    entity_type      VARCHAR(32)   NOT NULL,
    entity_id        UUID,
    finding_type     VARCHAR(48)   NOT NULL,
    severity         VARCHAR(16)   NOT NULL DEFAULT 'WARN',
    local_state      TEXT,
    upstream_state   TEXT,
    detected_at      TIMESTAMPTZ   NOT NULL,
    resolved_at      TIMESTAMPTZ,
    resolution_note  VARCHAR(1024),
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL,
    CONSTRAINT reconciliation_findings_run_fk
        FOREIGN KEY (run_id) REFERENCES reconciliation_runs (id) ON DELETE RESTRICT,
    CONSTRAINT reconciliation_findings_entity_check
        CHECK (entity_type IN ('CONTRIBUTION', 'PAYOUT', 'LOAN')),
    CONSTRAINT reconciliation_findings_type_check
        CHECK (finding_type IN (
            'UPSTREAM_MISSING',
            'LOCAL_MISSING',
            'STATUS_MISMATCH',
            'AMOUNT_MISMATCH',
            'REFERENCE_MISMATCH',
            'UPSTREAM_ERROR'
        )),
    CONSTRAINT reconciliation_findings_severity_check
        CHECK (severity IN ('INFO', 'WARN', 'CRITICAL'))
);

CREATE INDEX reconciliation_findings_run_idx
    ON reconciliation_findings (run_id);

CREATE INDEX reconciliation_findings_entity_idx
    ON reconciliation_findings (entity_type, entity_id);

-- Partial index for the admin dashboard's "open findings" view.
CREATE INDEX reconciliation_findings_open_idx
    ON reconciliation_findings (detected_at DESC)
    WHERE resolved_at IS NULL;
