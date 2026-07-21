package com.esusu.backend.user;

/**
 * Lifecycle status for a user account.
 *
 * <p>Financial records must never be hard-deleted (spec §3), so users
 * requesting deletion transition to {@link #DELETED} rather than being
 * removed from the table.
 */
public enum UserStatus {
    ACTIVE,
    SUSPENDED,
    DELETED
}
