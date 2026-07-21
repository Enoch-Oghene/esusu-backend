-- =============================================================================
-- V13__trust_score_events.sql
-- Append-only ledger of trust-score deltas (§3, §9).
--
-- users.trust_score is the running sum of score_delta across a user's rows
-- in this table. Rows are never updated or deleted — corrections come as a
-- new MANUAL_ADJUSTMENT event with the opposite delta.
--
-- score_delta is signed: negative values are penalties (late/missed/default),
-- positive values are rewards (on-time, loan repaid).
--
-- source_entity_id is polymorphic (points at Contribution, Loan,
-- LoanRepayment, or Payout depending on event_type) and therefore has
-- NO foreign key — same pattern as ledger_transactions.source_entity_id.
-- =============================================================================

CREATE TABLE trust_score_events (
    id                UUID         PRIMARY KEY,
    user_id           UUID         NOT NULL,
    event_type        VARCHAR(32)  NOT NULL,
    score_delta       INTEGER      NOT NULL,
    source_entity_id  UUID,
    description       VARCHAR(512),
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT trust_score_events_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT trust_score_events_type_check
        CHECK (event_type IN (
            'ON_TIME_PAYMENT', 'LATE_PAYMENT', 'DEFAULT', 'LOAN_REPAID',
            'CONTRIBUTION_MISSED', 'LOAN_APPROVED', 'MANUAL_ADJUSTMENT'
        ))
);

-- "Show me this user's trust-score history, most recent first" — the
-- loan-eligibility engine's core lookup (§9).
CREATE INDEX trust_score_events_user_created_idx
    ON trust_score_events (user_id, created_at);

-- Recompute-a-user's-score query: "sum every delta for this user."
-- The (user_id, created_at) index above already covers this equally well;
-- keeping event_type indexed for cohort analytics ("how many defaults last month?").
CREATE INDEX trust_score_events_event_type_idx
    ON trust_score_events (event_type);
