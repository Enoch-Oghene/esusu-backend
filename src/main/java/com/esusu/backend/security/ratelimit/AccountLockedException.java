package com.esusu.backend.security.ratelimit;

/**
 * Signals that the caller's account is currently locked out due to
 * repeated failed logins (Phase 11 §14). Mapped to HTTP 423 (Locked)
 * by the auth controller's exception handler.
 */
public class AccountLockedException extends RuntimeException {
    public AccountLockedException(String message) {
        super(message);
    }
}
