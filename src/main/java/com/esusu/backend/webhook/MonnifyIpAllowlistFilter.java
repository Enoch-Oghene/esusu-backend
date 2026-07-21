package com.esusu.backend.webhook;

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
 * IP allowlist for the public Monnify webhook endpoint (Phase 11 §14).
 * Rejects requests with a 403 BEFORE signature verification even runs,
 * so a leaked URL can't be used to burn our DB with fake-signed rows.
 *
 * <p>Only applied to {@code POST /api/v1/webhooks/monnify}. Every other
 * request path passes straight through — the filter is a scoped
 * pre-check, not a global network policy.
 *
 * <p><b>Order:</b> runs BEFORE Spring Security's filter chain because
 * we want to short-circuit before any of the auth machinery touches the
 * request. Signalled via {@link Order} with a value below Spring
 * Security's default (which starts around {@code SecurityProperties.DEFAULT_FILTER_ORDER}
 * = -100). We use {@code -110}.
 *
 * <p><b>enabled=false</b>: the filter no-ops entirely, letting all
 * requests through. Used in sandbox and local so smoke tests can post
 * from arbitrary IPs. In live this MUST be true.
 *
 * <p>Private-range trust: when {@link MonnifyIpAllowlistProperties#trustPrivateRanges}
 * is true, requests from RFC-1918 / loopback IPs pass regardless of the
 * allowlist. That's for behind-a-load-balancer topologies where the
 * effective remote address is the LB (private) and the real client IP
 * comes via {@code X-Forwarded-For}, which the filter checks first.
 */
@Component
@Profile({"sandbox", "live"})
@Order(-110)
public class MonnifyIpAllowlistFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(MonnifyIpAllowlistFilter.class);

    private static final String WEBHOOK_PATH = "/api/v1/webhooks/monnify";

    private final MonnifyIpAllowlistProperties props;
    private final CidrMatcher matcher;

    public MonnifyIpAllowlistFilter(MonnifyIpAllowlistProperties props) {
        this.props = props;
        this.matcher = new CidrMatcher(props.allowedCidrs());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // Only gate the specific webhook path. Do NOT prefix-match here —
        // an /api/v1/webhooks/foo bypasses this filter and 404s naturally.
        if (!WEBHOOK_PATH.equals(request.getRequestURI())) {
            chain.doFilter(request, response);
            return;
        }

        // Master switch off — skip. Used in sandbox / local.
        if (!props.enabled()) {
            chain.doFilter(request, response);
            return;
        }

        String sourceIp = extractSourceIp(request);

        if (props.trustPrivateRanges() && isPrivateOrLoopback(sourceIp)) {
            chain.doFilter(request, response);
            return;
        }

        if (matcher.matches(sourceIp)) {
            chain.doFilter(request, response);
            return;
        }

        log.warn("Rejected webhook from non-allowlisted IP: {}", sourceIp);
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"ip_not_allowed\"}");
    }

    private static String extractSourceIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        return request.getRemoteAddr();
    }

    private static boolean isPrivateOrLoopback(String ip) {
        if (ip == null) return false;
        return ip.startsWith("127.")
                || ip.startsWith("10.")
                || ip.startsWith("192.168.")
                || ip.equals("::1")
                || ip.startsWith("172.16.") || ip.startsWith("172.17.")
                || ip.startsWith("172.18.") || ip.startsWith("172.19.")
                || ip.startsWith("172.2")   // 172.20-29
                || ip.startsWith("172.30.") || ip.startsWith("172.31.")
                || ip.startsWith("0:0:0:0:0:0:0:1");
    }
}
