package com.esusu.backend.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.esusu.backend.audit.AuditLog;
import com.esusu.backend.audit.AuditLogRepository;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupFrequency;
import com.esusu.backend.group.GroupMembership;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.group.GroupType;
import com.esusu.backend.group.GroupVisibility;
import com.esusu.backend.group.MembershipRole;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.user.KycTier;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Integration test asserting that
 * {@code @Auditable}-annotated service methods produce
 * {@code audit_logs} rows via the Phase 11 {@code AuditingAspect}
 * (follow-up #3).
 *
 * <p>Flow: signup + verify OTP → bump the user's tier to TIER_1 via the
 * sandbox diagnostics endpoint → re-login for a fresh JWT that carries
 * the new tier → seed a group + membership directly via repositories
 * (avoids the {@code GroupService.create} path which needs its own
 * KYC_TIER_2 dance) → hit
 * {@code POST /api/v1/groups/{groupId}/loans} which invokes
 * {@code LoanService.request} — annotated
 * {@code @Auditable(action="LOAN_REQUEST", entityType="Loan")} →
 * assert an {@code audit_logs} row landed for that action with the
 * caller as {@code actor_id} and the group as {@code entity_id} (the
 * aspect resolves entity id from the first UUID arg, which is
 * {@code groupId} in this signature).
 */
class AuditFlowIT extends AbstractSandboxIT {

    private static final String PHONE = "+2348050000001";
    private static final String PASSWORD = "AuditFlowTest1!";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private StringRedisTemplate redis;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMembershipRepository memberships;
    @Autowired private AuditLogRepository auditLogs;

    @Test
    @DisplayName("@Auditable LOAN_REQUEST writes an audit_logs row via the AOP aspect")
    void loanRequestWritesAuditLog() throws Exception {
        cleanup(PHONE);

        // ---- 1. Signup + verify ---------------------------------------
        mvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new SignupBody(PHONE, PASSWORD))))
                .andExpect(status().isOk());
        String otp = redis.opsForValue().get("otp:" + PHONE);
        mvc.perform(post("/api/v1/auth/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new VerifyOtpBody(PHONE, otp))))
                .andExpect(status().isOk());

        // Pull an initial token to authenticate the tier-bump call.
        String initialToken = login(PHONE, PASSWORD);

        // ---- 2. Bump tier to TIER_1 (endpoint requires an authenticated caller) ----
        mvc.perform(post("/api/v1/diagnostics/set-kyc-tier")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + initialToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new SetTierBody("TIER_1"))))
                .andExpect(status().isOk());

        User user = users.findByPhone(PHONE).orElseThrow();
        assertEquals(KycTier.TIER_1, user.getKycTier());

        // ---- 3. Fresh login → new JWT carries TIER_1 ----------------
        String tierToken = login(PHONE, PASSWORD);

        // ---- 4. Seed a group + ACTIVE membership --------------------
        Group group = seedGroup(user);
        seedMembership(group, user);

        // ---- 5. Record audit_logs baseline for this actor ----------
        long beforeCount = auditLogs.findAll().stream()
                .filter(a -> "LOAN_REQUEST".equals(a.getAction()))
                .filter(a -> a.getActor() != null
                        && a.getActor().getId().equals(user.getId()))
                .count();

        // ---- 6. Hit @Auditable POST /api/v1/groups/{gid}/loans ------
        mvc.perform(post("/api/v1/groups/" + group.getId() + "/loans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new LoanBody(new BigDecimal("500.00"), 3, "test"))))
                .andExpect(status().isOk());

        // ---- 7. Assert audit_logs row was written -------------------
        // The aspect resolves entity_id from the first UUID arg on the
        // annotated method — that's the groupId in LoanService.request,
        // NOT the loan id. This is a documented behaviour of the current
        // aspect (see AuditingAspect#firstUuidArg).
        List<AuditLog> loanRequestRows = auditLogs
                .findByEntityTypeAndEntityIdOrderByCreatedAtDesc("Loan", group.getId());
        assertFalse(loanRequestRows.isEmpty(),
                "AuditingAspect should have written a LOAN_REQUEST audit row");

        AuditLog row = loanRequestRows.get(0);
        assertEquals("LOAN_REQUEST", row.getAction());
        assertEquals("Loan", row.getEntityType());
        assertEquals(group.getId(), row.getEntityId(),
                "entity_id should be the first UUID arg — groupId — per the aspect's contract");
        assertNotNull(row.getActor(), "actor_id should have been resolved from Security context");
        assertEquals(user.getId(), row.getActor().getId(),
                "audit row's actor should be the JWT principal");
        assertNotNull(row.getMetadata(), "metadata should carry outcome=success on the happy path");
        assertTrue(row.getMetadata().contains("success"),
                "Expected 'success' in metadata, got: " + row.getMetadata());

        // Sanity: at least one row was added this run.
        long afterCount = auditLogs.findAll().stream()
                .filter(a -> "LOAN_REQUEST".equals(a.getAction()))
                .filter(a -> a.getActor() != null
                        && a.getActor().getId().equals(user.getId()))
                .count();
        assertTrue(afterCount > beforeCount,
                "Expected the LOAN_REQUEST audit row count for this actor to have risen");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private String login(String phone, String password) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new LoginBody(phone, password, null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("accessToken").asText();
    }

    private Group seedGroup(User creator) {
        Group g = new Group();
        g.setName("Audit Flow Test Group " + UUID.randomUUID());
        g.setType(GroupType.ROTATING);
        g.setCreator(creator);
        g.setContributionAmount(new BigDecimal("1000.00"));
        g.setFrequency(GroupFrequency.MONTHLY);
        g.setCycleStartDate(LocalDate.now());
        g.setStatus(GroupStatus.ACTIVE);
        g.setVisibility(GroupVisibility.PRIVATE);
        g.setMinTrustScore(0);
        return groups.save(g);
    }

    private void seedMembership(Group g, User u) {
        GroupMembership m = new GroupMembership();
        m.setGroup(g);
        m.setUser(u);
        m.setRole(MembershipRole.ADMIN);
        m.setStatus(MembershipStatus.ACTIVE);
        m.setJoinedAt(Instant.now());
        m.setPayoutOrder(1);
        memberships.save(m);
    }

    private void cleanup(String phone) {
        users.findByPhone(phone).ifPresent(u -> {
            // Drop any memberships / groups this user created from previous runs.
            memberships.findAll().stream()
                    .filter(m -> m.getUser() != null && m.getUser().getId().equals(u.getId()))
                    .forEach(m -> memberships.deleteById(m.getId()));
            groups.findAll().stream()
                    .filter(g -> g.getCreator() != null && g.getCreator().getId().equals(u.getId()))
                    .forEach(g -> groups.deleteById(g.getId()));
            users.deleteById(u.getId());
        });
        redis.delete("otp:" + phone);
    }

    record SignupBody(String phone, String password) {}
    record VerifyOtpBody(String phone, String otp) {}
    record LoginBody(String phone, String password, String deviceId) {}
    record SetTierBody(String tier) {}
    record LoanBody(BigDecimal amount, int termMonths, String purpose) {}
}
