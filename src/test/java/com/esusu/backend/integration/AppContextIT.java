package com.esusu.backend.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Full-context integration test (Phase 12).
 *
 * <p>Extends {@link AbstractSandboxIT} for the Testcontainers +
 * {@code @SpringBootTest} plumbing so all four ITs share one container
 * lifecycle. Assertions unchanged from the Phase 13 version — the
 * follow-up #3 refactor only lifted the container declarations upward.
 *
 * <p>Scope check: the Spring context bootstraps cleanly with all Phase 11
 * security beans present, Flyway migrations apply through V18, the
 * {@code /api/v1/health/db} endpoint responds, and every response
 * carries the Phase 11 hardened header set.
 */
class AppContextIT extends AbstractSandboxIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext ctx;

    @Test
    @DisplayName("Spring context bootstraps cleanly under sandbox profile with Testcontainers")
    void contextLoads() {
        assertNotNull(ctx);
        assertTrue(ctx.getBeanDefinitionCount() > 200,
                "Expected the full sandbox context, got only "
                        + ctx.getBeanDefinitionCount() + " beans");
    }

    @Test
    @DisplayName("Phase 11 security beans are present in the sandbox context")
    void phase11BeansPresent() {
        assertTrue(ctx.containsBean("securityFilterChain"),
                "SecurityConfig didn't produce a securityFilterChain");
        assertTrue(ctx.containsBean("cryptoService"),
                "CryptoService not registered — PII encryption won't work");
        assertTrue(ctx.containsBean("rateLimitService"),
                "RateLimitService not registered — rate limiting won't run");
        assertTrue(ctx.containsBean("auditingAspect"),
                "AuditingAspect not registered — no audit_logs will be written");
        assertTrue(ctx.containsBean("transactionPinAspect"),
                "TransactionPinAspect not registered — PIN gate won't enforce");
    }

    @Test
    @DisplayName("/api/v1/health/db returns UP — Flyway migrated + DataSource reachable")
    void healthDbReachable() throws Exception {
        mockMvc.perform(get("/api/v1/health/db"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("Public endpoints emit Phase 11 hardened response headers")
    void hardenedResponseHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/health/db"))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    var headers = result.getResponse();
                    assertEquals("nosniff", headers.getHeader("X-Content-Type-Options"));
                    assertEquals("DENY", headers.getHeader("X-Frame-Options"));
                    assertEquals("no-referrer", headers.getHeader("Referrer-Policy"));
                    assertNotNull(headers.getHeader("Strict-Transport-Security"),
                            "HSTS header missing — Phase 11.1 requestMatcher fix regressed?");
                    assertNotNull(headers.getHeader("Content-Security-Policy"));
                });
    }
}
