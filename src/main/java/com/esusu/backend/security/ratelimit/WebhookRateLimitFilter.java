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
 * Per-source-IP rate limiting for the Monnify webhook endpoint
 * (Phase 11 §13). Rejects with 429 when the bucket is empty.
 *
 * <p>Order: runs AFTER {@link com.esusu.backend.webhook.MonnifyIpAllowlistFilter}
 * (which is {@code -110}) but still before Spring Security. Rationale: if
 * the IP isn't on the allowlist we don't want to burn a Redis round-trip
 * on the rate-limit check — the IP filter is O(memory), the rate limiter
 * is a network call.
 */
@Component
@Profile({"sandbox", "live"})
@Order(-105)
public class WebhookRateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(WebhookRateLimitFilter.class);
    private static final String WEBHOOK_PATH = "/api/v1/webhooks/monnify";

    private final RateLimitService rateLimits;
    private final EsusuMetrics metrics;

    public WebhookRateLimitFilter(RateLimitService rateLimits, EsusuMetrics metrics) {
        this.rateLimits = rateLimits;
        this.metrics = metrics;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {

        if (!WEBHOOK_PATH.equals(request.getRequestURI())) {
            chain.doFilter(request, response);
            return;
        }

        String sourceIp = extractSourceIp(request);
        if (rateLimits.tryConsumeWebhook(sourceIp)) {
            chain.doFilter(request, response);
            return;
        }

        // Phase 13 metric: tagged bucket=webhook so the counter is
        // separable from auth rejections. Any 429 to Monnify triggers
        // their own retry — sustained rejections here are a self-inflicted
        // outage risk, not just a security signal.
        metrics.rateLimitRejected("webhook");
        log.warn("Webhook rate limit exceeded for {}", sourceIp);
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
