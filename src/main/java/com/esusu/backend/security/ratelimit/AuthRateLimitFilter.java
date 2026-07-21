package com.esusu.backend.security.ratelimit;

import com.esusu.backend.observability.EsusuMetrics;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-source-IP rate limiting for the auth surface (Phase 11 §13).
 * Applied to every path under {@code /api/v1/auth/} — signup, login,
 * verify-otp, refresh, resend-otp.
 *
 * <p>Rejects with 429 when exhausted. Independent of the per-phone
 * lockout ({@link LoginAttemptService}) which fires only on failed
 * login attempts against a specific phone; this filter also throttles
 * successful requests, and applies across the whole auth surface.
 *
 * <p>Runs at order {@code -105} — same as the webhook filter, but the
 * path filter inside {@code doFilterInternal} keeps them from stepping
 * on each other.
 */
@Component
@Profile({"sandbox", "live"})
@Order(-105)
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AuthRateLimitFilter.class);
    private static final String AUTH_PREFIX = "/api/v1/auth/";

    private final RateLimitService rateLimits;
    private final EsusuMetrics metrics;

    public AuthRateLimitFilter(RateLimitService rateLimits, EsusuMetrics metrics) {
        this.rateLimits = rateLimits;
        this.metrics = metrics;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {

        if (!request.getRequestURI().startsWith(AUTH_PREFIX)) {
            chain.doFilter(request, response);
            return;
        }

        String sourceIp = extractSourceIp(request);
        if (rateLimits.tryConsumeAuth(sourceIp)) {
            chain.doFilter(request, response);
            return;
        }

        // Phase 13 metric: tagged bucket=auth so the counter is separable
        // from webhook rejections. Sustained non-zero rate → either the
        // cap is too tight for legitimate traffic or an attack is active.
        metrics.rateLimitRejected("auth");
        log.warn("Auth rate limit exceeded for {} on {}", sourceIp, request.getRequestURI());
        response.setStatus(429);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"rate_limited\"}");
    }

    private static String extractSourceIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        return request.getRemoteAddr();
    }
}
