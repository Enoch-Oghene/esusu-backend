package com.esusu.backend.user;

/**
 * Platform-level role, distinct from {@code GroupMembershipRole} (which
 * is per-group). This gates access to admin surfaces added in Phase 10
 * (webhook re-drive, reconciliation) and any future platform-ops
 * endpoints.
 *
 * <p>Kept deliberately small — two values. If we ever need multiple
 * platform roles per user, this becomes a {@code user_roles} join table
 * and this enum stays as the vocabulary. Until then, a single column
 * on {@code users} is enough and keeps the JWT small.
 */
public enum Role {
    /** Every registered user starts here. */
    USER,
    /** Platform operator — sees admin endpoints. Bootstrap via the sandbox diagnostics endpoint. */
    ADMIN
}
