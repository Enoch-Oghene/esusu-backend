-- =============================================================================
-- V3__groups.sql
-- Groups and their memberships.
--
-- Note: "groups" (plural) and "group_memberships" — "group" is reserved
-- in SQL and cannot be used unquoted as a table name.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- groups
-- -----------------------------------------------------------------------------
CREATE TABLE groups (
    id                                 UUID           PRIMARY KEY,
    name                               VARCHAR(255)   NOT NULL,
    type                               VARCHAR(16)    NOT NULL,
    creator_id                         UUID           NOT NULL,
    contribution_amount                NUMERIC(19, 4) NOT NULL,
    frequency                          VARCHAR(16)    NOT NULL,
    cycle_start_date                   DATE           NOT NULL,
    status                             VARCHAR(16)    NOT NULL DEFAULT 'ACTIVE',
    visibility                         VARCHAR(16)    NOT NULL DEFAULT 'PRIVATE',
    min_trust_score                    INTEGER,
    allows_international_contributions BOOLEAN        NOT NULL DEFAULT FALSE,
    target_amount                      NUMERIC(19, 4),
    target_date                        DATE,
    version                            BIGINT         NOT NULL DEFAULT 0,
    created_at                         TIMESTAMPTZ    NOT NULL,
    updated_at                         TIMESTAMPTZ    NOT NULL,
    CONSTRAINT groups_creator_fk
        FOREIGN KEY (creator_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT groups_type_check
        CHECK (type IN ('ROTATING', 'TARGET')),
    CONSTRAINT groups_frequency_check
        CHECK (frequency IN ('DAILY', 'WEEKLY', 'MONTHLY')),
    CONSTRAINT groups_status_check
        CHECK (status IN ('ACTIVE', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT groups_visibility_check
        CHECK (visibility IN ('PUBLIC', 'PRIVATE')),
    CONSTRAINT groups_contribution_positive
        CHECK (contribution_amount > 0),
    CONSTRAINT groups_target_amount_positive
        CHECK (target_amount IS NULL OR target_amount > 0)
);

CREATE INDEX groups_creator_idx ON groups (creator_id);
CREATE INDEX groups_status_idx ON groups (status);
CREATE INDEX groups_visibility_idx ON groups (visibility);

-- -----------------------------------------------------------------------------
-- group_memberships
-- -----------------------------------------------------------------------------
CREATE TABLE group_memberships (
    id             UUID         PRIMARY KEY,
    group_id       UUID         NOT NULL,
    user_id        UUID         NOT NULL,
    payout_order   INTEGER,
    role           VARCHAR(16)  NOT NULL DEFAULT 'MEMBER',
    joined_at      TIMESTAMPTZ  NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL,
    updated_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT group_memberships_group_fk
        FOREIGN KEY (group_id) REFERENCES groups (id) ON DELETE RESTRICT,
    CONSTRAINT group_memberships_user_fk
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT group_memberships_role_check
        CHECK (role IN ('MEMBER', 'ADMIN', 'TREASURER')),
    CONSTRAINT group_memberships_status_check
        CHECK (status IN ('ACTIVE', 'EXITED', 'DEFAULTED'))
);

-- A user can only be in each group once. Spec §3 explicitly calls this out.
CREATE UNIQUE INDEX group_memberships_group_user_uk
    ON group_memberships (group_id, user_id);

-- For rotating groups, each payout slot within a group is unique.
CREATE UNIQUE INDEX group_memberships_group_payout_order_uk
    ON group_memberships (group_id, payout_order)
    WHERE payout_order IS NOT NULL;

CREATE INDEX group_memberships_user_idx ON group_memberships (user_id);
CREATE INDEX group_memberships_group_status_idx ON group_memberships (group_id, status);
