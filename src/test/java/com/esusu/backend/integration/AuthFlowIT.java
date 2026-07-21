package com.esusu.backend.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.esusu.backend.auth.jwt.JwtService;
import com.esusu.backend.auth.jwt.RefreshTokenStore;
import com.esusu.backend.auth.jwt.TokenType;
import com.esusu.backend.observability.EsusuMetrics;
import com.esusu.backend.security.ratelimit.LoginAttemptService;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.search.Search;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Integration test for the full auth lifecycle (follow-up #3).
 *
 * <p>Walks a single user through {@code signup → verify-otp → login →
 * refresh → logout} and asserts:
 *
 * <ul>
 *   <li>Every endpoint returns the expected shape at each stage.</li>
 *   <li>Refresh rotates: the old refresh token stops working the moment
 *       a new one is issued.</li>
 *   <li>Logout invalidates the current refresh token.</li>
 *   <li>The unverified user can't log in with a valid password.</li>
 *   <li>Wrong password increments the invalid-credentials counter.</li>
 *   <li>Follow-up #1's metric wiring actually ticks the
 *       {@code esusu.auth.login_attempt} counter at each outcome
 *       (closing follow-up #1's coverage gap).</li>
 * </ul>
 *
 * <p><b>OTP retrieval.</b> The {@link com.esusu.backend.auth.otp.OtpService}
 * writes the code to Redis under {@code otp:<phone>} — the sandbox
 * SmsProvider is a logging no-op. Reading directly from Redis is the
 * cleanest test hook and matches the pattern used by the shell smoke
 * tests. No SmsProvider fake needed.
 */
class AuthFlowIT extends AbstractSandboxIT {

    /** Distinct phone per test to avoid cross-test bleed if execution ordering shifts. */
    private static final String PHONE = "+2348030000001";
    private static final String PASSWORD = "IntegrationTest1!";
    private static final String WRONG_PASSWORD = "wrong-password-xyz";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private StringRedisTemplate redis;
    @Autowired private UserRepository users;
    @Autowired private JwtService jwtService;
    @Autowired private RefreshTokenStore refreshTokens;
    @Autowired private LoginAttemptService loginAttempts;
    @Autowired private MeterRegistry meterRegistry;
    @Autowired private EsusuMetrics metrics;

    @Test
    @DisplayName("Full auth lifecycle: signup → OTP verify → login → refresh → logout")
    void fullAuthLifecycle() throws Exception {
        // Pre-clean any lingering row / attempt counter / Redis OTP from previous runs.
        cleanup(PHONE);

        double beforeSuccess = counterCount("esusu.auth.login_attempt", "outcome", "success");
        double beforeInvalid = counterCount("esusu.auth.login_attempt", "outcome", "invalid_credentials");
        double beforeUnverified = counterCount("esusu.auth.login_attempt", "outcome", "unverified");

        // ---- 1. Signup ------------------------------------------------
        mvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new SignupBody(PHONE, PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value(PHONE))
                .andExpect(jsonPath("$.otpDispatched").value(true));

        // At this point the User row exists but isVerified=false.
        User signedUp = users.findByPhone(PHONE).orElseThrow();
        assertFalse(signedUp.isVerified(), "User should not yet be verified before OTP");

        // ---- 2. Verify OTP -------------------------------------------
        // Pull the code from Redis — that's how OtpService stored it.
        String otp = redis.opsForValue().get("otp:" + PHONE);
        assertNotNull(otp, "OTP should be in Redis under otp:" + PHONE);
        assertEquals(6, otp.length(), "OTP should be exactly 6 digits");

        String verifyBody = mvc.perform(post("/api/v1/auth/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new VerifyOtpBody(PHONE, otp))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.user.phone").value(PHONE))
                .andExpect(jsonPath("$.user.verified").value(true))
                .andReturn().getResponse().getContentAsString();

        JsonNode verifyJson = json.readTree(verifyBody);
        String accessAfterVerify = verifyJson.get("accessToken").asText();
        String refreshAfterVerify = verifyJson.get("refreshToken").asText();

        // JWT parses as expected — access is ACCESS type, refresh is REFRESH type.
        assertNotNull(jwtService.parse(accessAfterVerify, TokenType.ACCESS));
        assertNotNull(jwtService.parse(refreshAfterVerify, TokenType.REFRESH));

        // The user is now verified in the DB — the flag survives the transaction.
        assertTrue(users.findByPhone(PHONE).orElseThrow().isVerified());

        // ---- 3. Login (with a fresh session — proves password works) ----
        String loginBody = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new LoginBody(PHONE, PASSWORD, null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode loginJson = json.readTree(loginBody);
        String accessFromLogin = loginJson.get("accessToken").asText();
        String refreshFromLogin = loginJson.get("refreshToken").asText();

        // Login-issued tokens differ from verify-issued tokens.
        assertNotEquals(refreshAfterVerify, refreshFromLogin,
                "Each token-issuing exit should mint a distinct refresh");

        // ---- 4. Refresh (rotation) -----------------------------------
        String refreshResponseBody = mvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new RefreshBody(refreshFromLogin))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode refreshJson = json.readTree(refreshResponseBody);
        String refreshAfterRotate = refreshJson.get("refreshToken").asText();
        assertNotEquals(refreshFromLogin, refreshAfterRotate,
                "Refresh must ROTATE — old and new refresh tokens must differ");

        // Old refresh must now be rejected (proves rotation invalidates the old jti).
        mvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new RefreshBody(refreshFromLogin))))
                .andExpect(status().isUnauthorized());

        // ---- 5. Logout -----------------------------------------------
        mvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new RefreshBody(refreshAfterRotate))))
                .andExpect(status().isNoContent());

        // Newly-rotated refresh no longer works either — proves logout invalidation.
        mvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new RefreshBody(refreshAfterRotate))))
                .andExpect(status().isUnauthorized());

        // ---- 6. Metric assertion (closes follow-up #1's coverage gap) ----
        double afterSuccess = counterCount("esusu.auth.login_attempt", "outcome", "success");
        assertTrue(afterSuccess > beforeSuccess,
                "login_attempt{outcome=success} should have incremented, was "
                        + beforeSuccess + ", now " + afterSuccess);
        // Baseline/after invalid and unverified stay flat here — this test only exercises
        // the happy path. See the wrong-password test below for invalid_credentials.
        assertEquals(beforeInvalid,
                counterCount("esusu.auth.login_attempt", "outcome", "invalid_credentials"),
                "invalid_credentials counter should not have moved in the happy-path test");
        assertEquals(beforeUnverified,
                counterCount("esusu.auth.login_attempt", "outcome", "unverified"),
                "unverified counter should not have moved in the happy-path test");
    }

    @Test
    @DisplayName("Unverified user login is rejected with 'unverified' outcome + metric tick")
    void unverifiedLoginRejected() throws Exception {
        String phone = "+2348030000002";
        cleanup(phone);

        // Signup only — do NOT verify OTP.
        mvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new SignupBody(phone, PASSWORD))))
                .andExpect(status().isOk());

        double before = counterCount("esusu.auth.login_attempt", "outcome", "unverified");

        // Login with correct password but unverified account — must be rejected.
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new LoginBody(phone, PASSWORD, null))))
                .andExpect(status().isUnauthorized());

        double after = counterCount("esusu.auth.login_attempt", "outcome", "unverified");
        assertTrue(after > before, "unverified outcome counter should have incremented");
    }

    @Test
    @DisplayName("Wrong password increments invalid_credentials counter")
    void wrongPasswordCounterTicks() throws Exception {
        String phone = "+2348030000003";
        cleanup(phone);

        // Signup + verify so the user is fully active.
        mvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new SignupBody(phone, PASSWORD))))
                .andExpect(status().isOk());
        String otp = redis.opsForValue().get("otp:" + phone);
        mvc.perform(post("/api/v1/auth/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new VerifyOtpBody(phone, otp))))
                .andExpect(status().isOk());

        double before = counterCount("esusu.auth.login_attempt", "outcome", "invalid_credentials");

        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new LoginBody(phone, WRONG_PASSWORD, null))))
                .andExpect(status().isUnauthorized());

        double after = counterCount("esusu.auth.login_attempt", "outcome", "invalid_credentials");
        assertTrue(after > before,
                "invalid_credentials counter should have incremented, was "
                        + before + ", now " + after);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Zero out cross-test state for a given phone — lets tests re-run in-place. */
    private void cleanup(String phone) {
        users.findByPhone(phone).ifPresent(u -> users.deleteById(u.getId()));
        redis.delete("otp:" + phone);
        loginAttempts.recordSuccess(phone);  // clears failure counter + lockout
    }

    /** Reads a Micrometer counter's aggregate count, tolerant of a missing meter (returns 0). */
    private double counterCount(String name, String tagKey, String tagValue) {
        Search s = meterRegistry.find(name).tag(tagKey, tagValue);
        var counter = s.counter();
        return counter == null ? 0.0 : counter.count();
    }

    // Inline DTO records — the real DTOs are on the classpath but re-declaring
    // shape here keeps the test self-documenting and doesn't couple it to
    // future DTO renames.
    record SignupBody(String phone, String password) {}
    record VerifyOtpBody(String phone, String otp) {}
    record LoginBody(String phone, String password, String deviceId) {}
    record RefreshBody(String refreshToken) {}
}
