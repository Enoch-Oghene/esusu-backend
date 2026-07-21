package com.esusu.backend.security.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the Bucket4j-Redis rate limiting layer (Phase 11
 * §13). Two independent buckets — one per public surface — because
 * they have different threat models and different natural rates:
 *
 * <ul>
 *   <li>{@link #webhook} — the Monnify webhook receiver. High volume
 *       expected in a live cluster (every disbursement, every reserved
 *       account credit), so the default capacity is generous. Limits
 *       exist to catch a specific abuse case: a leaked URL being used
 *       to burn our DB with fake-signed rows (each of which persists
 *       as INVALID_SIGNATURE).</li>
 *   <li>{@link #auth} — the /api/v1/auth/* surface. Low volume per real
 *       user, so tight caps here throttle credential-stuffing and OTP
 *       enumeration bots.</li>
 * </ul>
 *
 * <p>Also configures per-phone login lockout: after
 * {@link Lockout#failuresThreshold} failed logins inside
 * {@link Lockout#windowSeconds}, the phone is locked out for
 * {@link Lockout#lockoutSeconds}. Independent of the auth bucket
 * because it's per-identity, not per-IP.
 *
 * <p>All limits configurable per profile — sandbox uses small numbers
 * so the smoke test can trip them quickly.
 */
@ConfigurationProperties(prefix = "esusu.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        Bucket webhook,
        Bucket auth,
        Lockout lockout
) {
    public RateLimitProperties {
        if (webhook == null) webhook = new Bucket(120, 60);
        if (auth == null) auth = new Bucket(20, 60);
        if (lockout == null) lockout = new Lockout(5, 300, 900);
    }

    /**
     * Token-bucket parameters. {@code capacity} tokens refill every
     * {@code refillPeriodSeconds} seconds (linear refill, not
     * greedy — Bucket4j's default {@code Refill.intervally}).
     */
    public record Bucket(long capacity, long refillPeriodSeconds) {}

    /**
     * Per-phone lockout after too many failed logins.
     *
     * @param failuresThreshold how many failures inside the window before lockout kicks in
     * @param windowSeconds     rolling window over which failures are counted
     * @param lockoutSeconds    lockout duration once the threshold is hit
     */
    public record Lockout(int failuresThreshold, int windowSeconds, int lockoutSeconds) {}
}
