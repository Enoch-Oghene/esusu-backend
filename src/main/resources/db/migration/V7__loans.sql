-- =============================================================================
-- V7__loans.sql
-- Savings-backed micro-loans and their repayment schedules (§9).
-- =============================================================================

CREATE TABLE loans (
    id                              UUID           PRIMARY KEY,
    user_id                         UUID           NOT NULL,
    group_id                        UUID,
    principal                       NUMERIC(19, 4) NOT NULL,
    interest_rate                   NUMERIC(6, 4)  NOT NULL,
    term_months                     INTEGER        NOT NULL,
    status                          VARCHAR(32)    NOT NULL DEFAULT 'PENDING_APPROVAL',
    disbursed_at                    TIMESTAMPTZ,
    monnify_disbursement_reference  VARCHAR(255),
    missed_repayment_count          INTEGER        NOT NULL DEFAULT 0,
    version                         BIGINT         NOT NULL DEFAULT 0,
    created_at                      TIMESTAMPTZ    NOT NULL,
    updated_at                      TIMESTAMPTZ    NOT NULL,
    CONSTRAINT loans_user_fk
        FOREIGN KEY (user_id)  REFERENCES users  (id) ON DELETE RESTRICT,
    CONSTRAINT loans_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT loans_principal_positive
        CHECK (principal > 0),
    CONSTRAINT loans_interest_rate_non_negative
        CHECK (interest_rate >= 0),
    CONSTRAINT loans_term_positive
        CHECK (term_months > 0),
    CONSTRAINT loans_status_check
        CHECK (status IN (
            'PENDING_APPROVAL', 'APPROVED', 'DISBURSED', 'REPAYING',
            'REPAID', 'DEFAULTED', 'REJECTED', 'CANCELLED'
        )),
    CONSTRAINT loans_missed_non_negative
        CHECK (missed_repayment_count >= 0)
);

CREATE UNIQUE INDEX loans_monnify_disbursement_ref_uk
    ON loans (monnify_disbursement_reference)
    WHERE monnify_disbursement_reference IS NOT NULL;

CREATE INDEX loans_user_idx        ON loans (user_id);
CREATE INDEX loans_status_idx      ON loans (status);
CREATE INDEX loans_group_idx       ON loans (group_id) WHERE group_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- loan_repayments
-- -----------------------------------------------------------------------------
CREATE TABLE loan_repayments (
    id                             UUID           PRIMARY KEY,
    loan_id                        UUID           NOT NULL,
    installment_number             INTEGER        NOT NULL,
    due_date                       DATE           NOT NULL,
    amount                         NUMERIC(19, 4) NOT NULL,
    paid_at                        TIMESTAMPTZ,
    status                         VARCHAR(16)    NOT NULL DEFAULT 'PENDING',
    monnify_transaction_reference  VARCHAR(255),
    failure_reason                 VARCHAR(255),
    version                        BIGINT         NOT NULL DEFAULT 0,
    created_at                     TIMESTAMPTZ    NOT NULL,
    updated_at                     TIMESTAMPTZ    NOT NULL,
    CONSTRAINT loan_repayments_loan_fk
        FOREIGN KEY (loan_id) REFERENCES loans (id) ON DELETE RESTRICT,
    CONSTRAINT loan_repayments_installment_positive
        CHECK (installment_number > 0),
    CONSTRAINT loan_repayments_amount_positive
        CHECK (amount > 0),
    CONSTRAINT loan_repayments_status_check
        CHECK (status IN ('PENDING', 'PAID', 'LATE', 'FAILED', 'WAIVED'))
);

CREATE UNIQUE INDEX loan_repayments_loan_installment_uk
    ON loan_repayments (loan_id, installment_number);

CREATE UNIQUE INDEX loan_repayments_monnify_ref_uk
    ON loan_repayments (monnify_transaction_reference)
    WHERE monnify_transaction_reference IS NOT NULL;

CREATE INDEX loan_repayments_due_status_idx ON loan_repayments (due_date, status);
