package com.esusu.backend.diagnostics;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
 */
@RestController
@RequestMapping("/api/v1/diagnostics")
@Profile("sandbox")
@Tag(name = "Diagnostics (sandbox)",
     description = "Development conveniences — SANDBOX profile only, never LIVE")
public class OtpPeekController {

    private static final Logger log = LoggerFactory.getLogger(OtpPeekController.class);

    private final StringRedisTemplate redis;

    public OtpPeekController(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @GetMapping("/otp/{phone}")
    @Operation(summary = "Peek at a phone's pending OTP (sandbox only)",
               description = "Returns the current 6-digit OTP for the given phone number if one is pending in Redis. "
                           + "Used by the frontend to auto-fill the OTP field during demos and by judges to complete "
                           + "signup without needing SMS. Returns 404 if no OTP is pending.")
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