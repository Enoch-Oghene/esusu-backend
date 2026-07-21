package com.esusu.backend.diagnostics;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sandbox-only OTP peek endpoint (demo convenience).
 *
 * <p>Under {@code local} and {@code sandbox} profiles the SMS provider is
 * {@link com.esusu.backend.auth.otp.LoggingSmsProvider} — it writes OTPs
 * to Redis under {@code otp:<phone>} and logs them to the console but
 * never sends a real SMS. That's fine for local dev where the developer
 * can read the console. It's NOT fine for a hosted sandbox demo where
 * judges hit the deployed app from another network and can't see the
 * console output.
 *
 * <p>This controller exposes a lightweight lookup so the frontend can
 * reveal the OTP on the OTP-entry screen (or a judge can hit the URL
 * directly). Profile-scoped to {@code sandbox} only — never {@code live}.
 *
 * <p><b>Under no circumstances</b> should this file be lifted to a live
 * profile. If real SMS delivery is wired in a future phase (Termii,
 * Twilio, etc.), this endpoint stays sandbox-scoped as a fallback for
 * demo/testing.
 *
 * <p>Spring Security's {@code PUBLIC_PATHS} whitelist includes
 * {@code /api/v1/diagnostics/otp/**} so this endpoint is reachable
 * without a Bearer token — the caller hasn't authenticated yet at that
 * point in the signup flow, so requiring auth would defeat the purpose.
 */
@RestController
@RequestMapping("/api/v1/diagnostics")
@Profile("sandbox")
public class OtpPeekController {

    private static final Logger log = LoggerFactory.getLogger(OtpPeekController.class);

    private final StringRedisTemplate redis;

    public OtpPeekController(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Returns the current 6-digit OTP for {@code phone} from Redis, or
     * 404 if no OTP is pending. The caller then either types the value
     * into the OTP-entry screen or the frontend fills it in
     * automatically.
     */
    @GetMapping("/otp/{phone}")
    public ResponseEntity<Map<String, String>> peek(@PathVariable String phone) {
        String otp = redis.opsForValue().get("otp:" + phone);
        if (otp == null) {
            log.debug("[OtpPeek] no OTP found for phone={}", phone);
            return ResponseEntity.status(404).body(Map.of(
                "error", "no_otp_pending",
                "message", "No OTP is currently pending for this phone. Trigger signup or resend-otp first."
            ));
        }
        log.info("[OtpPeek] revealed OTP for phone={} (sandbox demo convenience)", phone);
        return ResponseEntity.ok(Map.of(
            "phone", phone,
            "otp", otp,
            "notice", "Sandbox convenience endpoint. Not available in live."
        ));
    }
}