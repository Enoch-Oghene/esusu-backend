package com.esusu.backend.auth.jwt;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;


@Component
@Profile("!test")
public class RefreshTokenStore {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenStore.class);

    /** Redis key prefix — {@code refresh_token:<jti>} → user UUID. */
    private static final String KEY_PREFIX = "refresh_token:";

    private final StringRedisTemplate redis;

    public RefreshTokenStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Registers a freshly-issued refresh token as active.
     *
     * @param jti       the token's unique id (from the JWT {@code jti} claim)
     * @param userId    who the token belongs to (stored as value for later
     *                  logout-all-sessions scans)
     * @param expiresAt the token's expiry; used as the Redis TTL so
     *                  stale whitelist entries garbage-collect themselves
     */
    public void register(String jti, UUID userId, Instant expiresAt) {
        Duration ttl = Duration.between(Instant.now(), expiresAt);
        if (ttl.isNegative() || ttl.isZero()) {
            // Refuse to register a token that's already expired — defensive.
            log.warn("Refusing to register already-expired refresh token jti={}", jti);
            return;
        }
        redis.opsForValue().set(KEY_PREFIX + jti, userId.toString(), ttl);
    }

    /**
     * Confirms a refresh token's jti is still active. Called on every
     * refresh / logout attempt. Returns true iff Redis has the key.
     */
    public boolean isActive(String jti) {
        return Boolean.TRUE.equals(redis.hasKey(KEY_PREFIX + jti));
    }

    /**
     * Invalidates a single refresh token. Idempotent — deleting a
     * non-existent key is a no-op.
     */
    public void invalidate(String jti) {
        redis.delete(KEY_PREFIX + jti);
    }
}
