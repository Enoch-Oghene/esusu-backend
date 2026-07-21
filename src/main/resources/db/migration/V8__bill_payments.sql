-- =============================================================================
-- V8__bill_payments.sql
-- Bills (electricity / airtime / data / cable) purchased via Monnify (§8).
-- =============================================================================

CREATE TABLE bill_payments (
    id                  UUID           PRIMARY KEY,
    user_id             UUID           NOT NULL,
    biller_type         VARCHAR(16)    NOT NULL,
    biller_code         VARCHAR(64)    NOT NULL,
    product_code        VARCHAR(64),
    customer_reference  VARCHAR(128)   NOT NULL,
    customer_name       VARCHAR(255),
    amount              NUMERIC(19, 4) NOT NULL,
    status              VARCHAR(32)    NOT NULL DEFAULT 'PENDING_VALIDATION',
    monnify_reference   VARCHAR(255),
    delivery_token      VARCHAR(255),
    validated_at        TIMESTAMPTZ,
    completed_at        TIMESTAMPTZ,
    failure_reason      VARCHAR(512),
    version             BIGINT         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ    NOT NULL,
    updated_at          TIMESTAMPTZ    NOT NULL,
    CONSTRAINT bill_payments_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT bill_payments_amount_positive
        CHECK (amount > 0),
    CONSTRAINT bill_payments_biller_type_check
        CHECK (biller_type IN ('ELECTRICITY', 'AIRTIME', 'DATA', 'CABLE')),
    CONSTRAINT bill_payments_status_check
        CHECK (status IN (
            'PENDING_VALIDATION', 'VALIDATED', 'PROCESSING',
            'COMPLETED', 'FAILED'
        ))
);

CREATE UNIQUE INDEX bill_payments_monnify_ref_uk
    ON bill_payments (monnify_reference)
    WHERE monnify_reference IS NOT NULL;

CREATE INDEX bill_payments_user_status_idx ON bill_payments (user_id, status);
CREATE INDEX bill_payments_biller_status_idx ON bill_payments (biller_type, status);
