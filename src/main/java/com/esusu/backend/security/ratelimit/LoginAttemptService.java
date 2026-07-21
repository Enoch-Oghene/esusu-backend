package com.esusu.backend.security.ratelimit;

import com.esusu.backend.observability.EsusuMetrics;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Per-phone login-failure counter with lockout window (Phase 11 §14).
 *
 * <p>Two Redis keys per phone:
 * <ul>
 *   <li>{@code esusu:login:fail:{phone}} — an incrementing counter with
 *       TTL equal to the rolling window. Reset on any successful login.</li>
 *   <li>{@code esusu:login:lock:{phone}} — a fixed-value marker; presence
 *       means "locked until this key expires." TTL is
 *       {@link RateLimitProperties.Lockout#lockoutSeconds}.</li>
 * </ul>
 *
 * <p>Behaviour: {@link #checkNotLocked(String)} throws
 * {@link AccountLockedException} if the lockout key is present.
 * {@link #recordFailure(String)} increments the counter; if it reaches
 * the threshold it sets the lockout key and returns {@code true} (so
 * the caller can decide to surface a specific message).
 * {@link #recordSuccess(String)} deletes both keys.
 *
 * <p>Independent from {@link AuthRateLimitFilter} — that one is per-IP
 * and covers all auth endpoints; this one is per-phone and only kicks
 * in on failed login attempts. Both can fire on the same request.
 */
@Service
@Profile("!test")
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private static final String FAIL_KEY_PREFIX = "esusu:login:fail:";
    private static final String LOCK_KEY_PREFIX = "esusu:login:lock:";

    private final StringRedisTemplate redis;
    private final RateLimitProperties props;
    private final EsusuMetrics metrics;

    public LoginAttemptService(StringRedisTemplate redis,
                               RateLimitProperties props,
                               EsusuMetrics metrics) {
        this.redis = redis;
        this.props = props;
        this.metrics = metrics;
    }

    /** @throws AccountLockedException if the phone is currently locked out. */
    public void checkNotLocked(String phone) {
        Boolean locked = redis.hasKey(LOCK_KEY_PREFIX + phone);
        if (Boolean.TRUE.equals(locked)) {
            Long ttl = redis.getExpire(LOCK_KEY_PREFIX + phone);
            throw new AccountLockedException(
                    "Account locked due to repeated failed logins. Try again in "
                            + (ttl == null ? "a few minutes" : ttl + " seconds") + ".");
        }
    }

    /**
     * Records a failed login. Returns true if this failure tripped the
     * lockout threshold (so the caller can log it specifically).
     */
    public boolean recordFailure(String phone) {
        String key = FAIL_KEY_PREFIX + phone;
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1L) {
            // First failure in this window — set the window TTL. Subsequent
            // increments inside the window inherit this TTL.
            redis.expire(key, Duration.ofSeconds(props.lockout().windowSeconds()));
        }
        if (n != null && n >= props.lockout().failuresThreshold()) {
            redis.opsForValue().set(
                    LOCK_KEY_PREFIX + phone, "1",
                    Duration.ofSeconds(props.lockout().lockoutSeconds()));
            // Clear the counter so a released lockout starts clean.
            redis.delete(key);
            // Phase 13 metric: fires exactly once per lockout engagement
            // (subsequent failed attempts against the locked phone throw
            // AccountLockedException upstream in AuthService and count as
            // login_attempt{outcome=locked}, not as another lockout).
            metrics.authLockout();
            log.warn("Login lockout engaged for phone={} after {} failures", phone, n);
            return true;
        }
        return false;
    }

    /** Clears both counter and (safety net) lockout key on a successful login. */
    public void recordSuccess(String phone) {
        redis.delete(FAIL_KEY_PREFIX + phone);
        redis.delete(LOCK_KEY_PREFIX + phone);
    }

    /** For sandbox smoke test only. */
    public boolean isLocked(String phone) {
        return Boolean.TRUE.equals(redis.hasKey(LOCK_KEY_PREFIX + phone));
    }
}
