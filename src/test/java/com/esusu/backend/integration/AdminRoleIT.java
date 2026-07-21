package com.esusu.backend.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.esusu.backend.auth.jwt.JwtService;
import com.esusu.backend.auth.jwt.TokenType;
import com.esusu.backend.user.Role;
import com.esusu.backend.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Integration test for the admin role promotion flow (follow-up #3).
 *
 * <p>Exercises the shape ops uses to bootstrap the first ADMIN in
 * sandbox: signup + verify to get a USER token, hit
 * {@code /api/v1/diagnostics/promote-admin} to elevate the DB row,
 * log back in to pick up the new role in the JWT claims, then
 * successfully hit a protected admin endpoint.
 *
 * <p>Key invariant: <b>the JWT snapshots the role at issue time</b>. A
 * user who's just been promoted still holds a USER-scoped access
 * token; the ADMIN privilege only takes effect after they re-authenticate
 * (login) or refresh. This test asserts that shape end-to-end and
 * demonstrates the failure surface (403 with the pre-promotion token,
 * 200 with the post-promotion one).
 *
 * <p>The admin endpoint hit is
 * {@code GET /api/v1/admin/reconciliation/runs} — no side effects, no
 * required body, so failure-path noise stays clean.
 */
class AdminRoleIT extends AbstractSandboxIT {

    private static final String PHONE = "+2348040000001";
    private static final String PASSWORD = "AdminFlowTest1!";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private StringRedisTemplate redis;
    @Autowired private UserRepository users;
    @Autowired private JwtService jwtService;

    @Test
    @DisplayName("USER → ADMIN promotion: pre-promotion token fails, post-promotion token succeeds")
    void adminPromotionFlow() throws Exception {
        cleanup(PHONE);

        // ---- 1. Signup + verify OTP → USER-scoped token ---------------
        mvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new SignupBody(PHONE, PASSWORD))))
                .andExpect(status().isOk());

        String otp = redis.opsForValue().get("otp:" + PHONE);
        assertNotNull(otp);

        String verifyBody = mvc.perform(post("/api/v1/auth/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new VerifyOtpBody(PHONE, otp))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String userToken = json.readTree(verifyBody).get("accessToken").asText();

        // Sanity: parsed access token's role claim is USER.
        JwtService.ParsedToken parsedUser = jwtService.parse(userToken, TokenType.ACCESS);
        assertEquals(Role.USER, parsedUser.role(),
                "Fresh signup should mint a USER-scoped token");

        // DB row confirms USER role.
        assertEquals(Role.USER,
                users.findByPhone(PHONE).orElseThrow().getRole());

        // ---- 2. Attempt admin endpoint with USER token → 403 --------
        mvc.perform(get("/api/v1/admin/reconciliation/runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // ---- 3. Promote via /promote-admin (requires an authenticated caller — USER is fine) ----
        mvc.perform(post("/api/v1/diagnostics/promote-admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk());

        // DB row now shows ADMIN.
        assertEquals(Role.ADMIN,
                users.findByPhone(PHONE).orElseThrow().getRole(),
                "promote-admin should have flipped the DB row to ADMIN");

        // ---- 4. Old USER token still fails — JWT snapshotted the pre-promotion role ----
        mvc.perform(get("/api/v1/admin/reconciliation/runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // ---- 5. Re-login → new token with ADMIN role in the claims ----
        String reloginBody = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new LoginBody(PHONE, PASSWORD, null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String adminToken = json.readTree(reloginBody).get("accessToken").asText();

        JwtService.ParsedToken parsedAdmin = jwtService.parse(adminToken, TokenType.ACCESS);
        assertEquals(Role.ADMIN, parsedAdmin.role(),
                "Fresh login post-promotion should mint an ADMIN-scoped token");

        // ---- 6. Admin token succeeds against the protected endpoint ----
        mvc.perform(get("/api/v1/admin/reconciliation/runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------

    private void cleanup(String phone) {
        users.findByPhone(phone).ifPresent(u -> users.deleteById(u.getId()));
        redis.delete("otp:" + phone);
    }

    record SignupBody(String phone, String password) {}
    record VerifyOtpBody(String phone, String otp) {}
    record LoginBody(String phone, String password, String deviceId) {}
}
