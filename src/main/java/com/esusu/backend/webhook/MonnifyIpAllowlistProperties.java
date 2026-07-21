package com.esusu.backend.webhook;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the Monnify webhook IP allowlist (Phase 11 §14).
 *
 * <p><b>enabled</b>: master switch. False in sandbox / local so smoke
 * tests can hit the webhook from arbitrary IPs. True in live, where
 * every rejected request would otherwise be a real one.
 *
 * <p><b>allowedCidrs</b>: whitelist of CIDR entries (e.g.
 * {@code "35.190.0.0/16"}, or single addresses like
 * {@code "203.0.113.7"}). Confirmed with Monnify support for the
 * production environment before rollout — the spec §14 note references
 * this explicitly. Sandbox test IPs vary and are not gated.
 *
 * <p>The filter still lets through requests from private ranges
 * ({@code 127.0.0.0/8}, {@code 10.0.0.0/8}, etc.) when
 * {@link #trustPrivateRanges} is true; useful when the app runs behind
 * a load balancer that terminates TLS and the effective remote address
 * is the LB. In that case the LB is expected to be inside a private
 * network, and the real source-IP validation happens via
 * {@code X-Forwarded-For} (which the filter also honours).
 */
@ConfigurationProperties(prefix = "esusu.webhook.monnify.allowlist")
public record MonnifyIpAllowlistProperties(
        boolean enabled,
        List<String> allowedCidrs,
        boolean trustPrivateRanges
) {
    public MonnifyIpAllowlistProperties {
        if (allowedCidrs == null) allowedCidrs = List.of();
    }
}
