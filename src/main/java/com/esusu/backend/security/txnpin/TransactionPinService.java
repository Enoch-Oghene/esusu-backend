package com.esusu.backend.security.txnpin;

import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transaction PIN operations (Phase 11 §12). Enrol, change, verify —
 * plus a Redis-backed attempt counter with lockout, using the same
 * shape as {@code LoginAttemptService} but scoped by user UUID
 * (transaction PINs are user-bound, phones are login-bound).
 *
 * <p>PIN format: 4 to 8 digits. Enforced here rather than in the DTO
 * so the change-PIN and enrol-PIN paths share one validator. Hashed
 * with the same BCrypt encoder used for passwords.
 *
 * <p>Fail-then-lockout: 5 wrong attempts in a 10-minute window locks
 * the PIN for 30 minutes. Hard-coded rather than config-bound because
 * PIN entry is a much narrower surface than login attempts — no
 * plausible operational reason to tune it per environment.
 */
@Service
@Profile("!test")
public class TransactionPinService {

    private static final Logger log = LoggerFactory.getLogger(TransactionPinService.class);

    private static final Pattern PIN_FORMAT = Pattern.compile("^[0-9]{4,8}$");

    // Attempt counters keyed by user UUID.
    private static final String FAIL_KEY_PREFIX = "esusu:pin:fail:";
    private static final String LOCK_KEY_PREFIX = "esusu:pin:lock:";
    private static final int ATTEMPT_THRESHOLD = 5;
    private static final Duration WINDOW = Duration.ofMinutes(10);
    private static final Duration LOCKOUT = Duration.ofMinutes(30);

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final StringRedisTemplate redis;

    public TransactionPinService(UserRepository users,
                                 PasswordEncoder encoder,
                                 StringRedisTemplate redis) {
        this.users = users;
        this.encoder = encoder;
        this.redis = redis;
    }

    /** True once the user has enrolled a PIN. */
    public boolean hasPin(UUID userId) {
        return users.findById(userId)
                .map(u -> u.getTransactionPinHash() != null)
                .orElse(false);
    }

    /** Enrol first PIN. Rejects if one is already set — callers must go through {@link #changePin}. */
    @Transactional
    public void enrolPin(UUID userId, String pin) {
        validate(pin);
        User u = users.findById(userId)
                .orElseThrow(() -> new IllegalStateException("User not found: " + userId));
        if (u.getTransactionPinHash() != null) {
            throw new IllegalStateException(
                    "PIN already set. Use /api/v1/users/me/pin/change to update it.");
        }
        u.setTransactionPinHash(encoder.encode(pin));
        users.save(u);
        log.info("Transaction PIN enrolled for userId={}", userId);
    }

    /** Change an existing PIN. Requires the current PIN to authorise. */
    @Transactional
    public void changePin(UUID userId, String currentPin, String newPin) {
        validate(newPin);
        User u = users.findById(userId)
                .orElseThrow(() -> new IllegalStateException("User not found: " + userId));
        if (u.getTransactionPinHash() == null) {
            throw new TransactionPinException(TransactionPinException.Reason.NOT_SET,
                    "No PIN is currently set — call /enrol first.");
        }
        if (!encoder.matches(currentPin, u.getTransactionPinHash())) {
            recordFailure(userId);
            throw new TransactionPinException(TransactionPinException.Reason.MISMATCH,
                    "Current PIN does not match.");
        }
        u.setTransactionPinHash(encoder.encode(newPin));
        users.save(u);
        clearAttempts(userId);
        log.info("Transaction PIN rotated for userId={}", userId);
    }

    /**
     * Verifies {@code pin} against the stored hash for the given user.
     * Throws {@link TransactionPinException} on any failure path, so
     * the aspect can rethrow directly.
     */
    public void verify(UUID userId, String pin) {
        checkNotLocked(userId);

        User u = users.findById(userId)
                .orElseThrow(() -> new IllegalStateException("User not found: " + userId));

        if (u.getTransactionPinHash() == null) {
            throw new TransactionPinException(TransactionPinException.Reason.NOT_SET,
                    "Transaction PIN not set. Enrol via POST /api/v1/users/me/pin.");
        }

        if (pin == null || !encoder.matches(pin, u.getTransactionPinHash())) {
            recordFailure(userId);
            throw new TransactionPinException(TransactionPinException.Reason.MISMATCH,
                    "Transaction PIN does not match.");
        }

        clearAttempts(userId);
    }

    // ------------------------------------------------------------------
    // Attempt counter — same shape as LoginAttemptService
    // ------------------------------------------------------------------

    private void checkNotLocked(UUID userId) {
        if (Boolean.TRUE.equals(redis.hasKey(LOCK_KEY_PREFIX + userId))) {
            Long ttl = redis.getExpire(LOCK_KEY_PREFIX + userId);
            throw new TransactionPinException(TransactionPinException.Reason.LOCKED,
                    "Too many failed PIN attempts. Try again in "
                            + (ttl == null ? "a few minutes" : ttl + " seconds") + ".");
        }
    }

    private void recordFailure(UUID userId) {
        String key = FAIL_KEY_PREFIX + userId;
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1L) {
            redis.expire(key, WINDOW);
        }
        if (n != null && n >= ATTEMPT_THRESHOLD) {
            redis.opsForValue().set(LOCK_KEY_PREFIX + userId, "1", LOCKOUT);
            redis.delete(key);
            log.warn("Transaction PIN lockout engaged for userId={}", userId);
        }
    }

    private void clearAttempts(UUID userId) {
        redis.delete(FAIL_KEY_PREFIX + userId);
        redis.delete(LOCK_KEY_PREFIX + userId);
    }

    private static void validate(String pin) {
        if (pin == null || !PIN_FORMAT.matcher(pin).matches()) {
            throw new IllegalArgumentException(
                    "Transaction PIN must be 4-8 digits.");
        }
    }
}
