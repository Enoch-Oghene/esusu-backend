package com.esusu.backend.auth.otp;

import java.security.SecureRandom;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;


@Service
@Profile("!test")
public class OtpService {

    private static final Logger log = LoggerFactory.getLogger(OtpService.class);

    /** How long an OTP remains valid. Short enough to limit brute-force, long enough for slow SMS delivery. */
    public static final Duration OTP_TTL = Duration.ofMinutes(5);

    private static final String KEY_PREFIX = "otp:";
    private static final SecureRandom RNG = new SecureRandom();

    private final StringRedisTemplate redis;
    private final SmsProvider smsProvider;

    public OtpService(StringRedisTemplate redis, SmsProvider smsProvider) {
        this.redis = redis;
        this.smsProvider = smsProvider;
    }

    /**
     * Generates a new OTP, stores it in Redis, dispatches it via the
     * configured SMS provider, and returns nothing — the caller does
     * not need the code, only the phone needs it.
     */
    public void generateAndSend(String phone) {
        String otp = randomSixDigit();
        redis.opsForValue().set(KEY_PREFIX + phone, otp, OTP_TTL);
        smsProvider.send(phone, "Your Esusu verification code is " + otp
                + ". It expires in " + OTP_TTL.toMinutes() + " minutes.");
        log.info("Issued OTP for phone={} via provider={} (ttl={}s)",
                phone, smsProvider.name(), OTP_TTL.toSeconds());
    }

    /**
     * Verifies the supplied OTP against the one on file for this phone.
     * Consumes the OTP on success — a matching code can only be redeemed
     * once. Wrong or missing OTPs return {@code false} without touching
     * the stored value, so legitimate retries within the TTL window still work.
     */
    public boolean verify(String phone, String submittedOtp) {
        if (submittedOtp == null || submittedOtp.isBlank()) {
            return false;
        }
        String key = KEY_PREFIX + phone;
        String stored = redis.opsForValue().get(key);
        if (stored == null) {
            log.info("OTP verify failed: no active OTP for phone={}", phone);
            return false;
        }
        if (!constantTimeEquals(stored, submittedOtp.trim())) {
            log.info("OTP verify failed: mismatch for phone={}", phone);
            return false;
        }
        redis.delete(key);
        return true;
    }

    private static String randomSixDigit() {
        // 100000..999999 keeps every OTP exactly 6 chars — no leading-zero surprises.
        return Integer.toString(100_000 + RNG.nextInt(900_000));
    }

    /**
     * Constant-time string comparison to prevent timing attacks that
     * could leak how much of an OTP guess was correct.
     */
    private static boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) return false;
        int result = 0;
        for (int i = 0; i < a.length(); i++) {
            result |= a.charAt(i) ^ b.charAt(i);
        }
        return result == 0;
    }
}
