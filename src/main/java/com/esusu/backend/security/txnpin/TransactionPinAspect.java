package com.esusu.backend.security.txnpin;

import com.esusu.backend.audit.AuditService;
import com.esusu.backend.observability.EsusuMetrics;
import com.esusu.backend.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * AOP aspect that enforces {@link RequiresTransactionPin} on every
 * annotated service method (Phase 11 sec 12).
 *
 * <p>Phase 12 addition ({@link #recordFailure}): when the PIN check
 * fails, an {@code audit_logs} row is written explicitly with
 * {@code action="TRANSACTION_PIN_FAILED"}. This closes the Phase 11
 * gap where PIN failures never reached the audit trail because the
 * {@code @Before} PIN check throws before the target method's
 * {@code @Around} audit aspect wraps it. Rows now capture actor + IP
 * + failure reason, so ops can spot repeated PIN failures against
 * high-value operations.
 *
 * <p>Order of operations:
 * <ol>
 *   <li>Resolve the current authenticated user from the SecurityContext.
 *       If there isn't one, the method wasn't reachable in the first
 *       place — throw a generic IllegalStateException as a sanity net.</li>
 *   <li>Pull the {@code X-Transaction-Pin} header off the current HTTP
 *       request via {@link RequestContextHolder}. Missing header ->
 *       {@code HEADER_MISSING}.</li>
 *   <li>Delegate to {@link TransactionPinService#verify} which handles
 *       lockout / mismatch / not-set and throws
 *       {@link TransactionPinException} accordingly.</li>
 *   <li>On thrown {@link TransactionPinException}, write an audit row.</li>
 * </ol>
 */
@Aspect
@Component
@Profile("!test")
public class TransactionPinAspect {

    private static final Logger log = LoggerFactory.getLogger(TransactionPinAspect.class);
    private static final String PIN_HEADER = "X-Transaction-Pin";

    private final TransactionPinService pinService;
    private final AuditService auditService;
    private final EsusuMetrics metrics;

    public TransactionPinAspect(TransactionPinService pinService,
                                AuditService auditService,
                                EsusuMetrics metrics) {
        this.pinService = pinService;
        this.auditService = auditService;
        this.metrics = metrics;
    }

    @Before("@annotation(com.esusu.backend.security.txnpin.RequiresTransactionPin)")
    public void check() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser principal)) {
            throw new IllegalStateException(
                    "@RequiresTransactionPin invoked without an authenticated caller - "
                            + "annotation on an unauthenticated endpoint?");
        }

        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            throw new TransactionPinException(TransactionPinException.Reason.HEADER_MISSING,
                    "Transaction PIN cannot be verified outside an HTTP request context.");
        }
        HttpServletRequest req = attrs.getRequest();
        String pin = req.getHeader(PIN_HEADER);

        if (pin == null || pin.isBlank()) {
            log.debug("Missing {} header on protected call userId={}", PIN_HEADER, principal.userId());
            throw new TransactionPinException(TransactionPinException.Reason.HEADER_MISSING,
                    "This action requires the " + PIN_HEADER + " header.");
        }

        pinService.verify(principal.userId(), pin);
    }

    /**
     * Phase 12: write a failure audit row when the PIN check throws.
     * Runs AFTER the exception is thrown but BEFORE the exception advice
     * translates it to an HTTP response. Uses {@link AuditService} which
     * writes in a {@code REQUIRES_NEW} transaction, so the row survives
     * even though the intercepted method's transaction never opened.
     *
     * <p>Silent by design if there's no authenticated principal (the
     * {@link #check} method would have thrown IllegalStateException
     * upstream anyway).
     */
    @AfterThrowing(
            pointcut = "@annotation(com.esusu.backend.security.txnpin.RequiresTransactionPin)",
            throwing = "ex"
    )
    public void recordFailure(JoinPoint jp, TransactionPinException ex) {
        UUID actorId = resolveActorId();
        String ip = currentIp();
        String userAgent = currentUserAgent();
        String method = jp.getSignature().toShortString();
        String metadata = "reason=" + ex.getReason() + " method=" + method;
        auditService.record(
                actorId,
                "TRANSACTION_PIN_FAILED",
                "User",
                actorId,   // subject of the audit IS the caller — no better entity handle here
                metadata,
                ip,
                userAgent);

        // Phase 13: also emit a Prometheus counter so dashboards / alerts
        // can catch a spike in PIN failures without tailing the audit table.
        metrics.pinFailure(ex.getReason().name());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static UUID resolveActorId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser p) {
            return p.userId();
        }
        return null;
    }

    private static String currentIp() {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) return null;
        HttpServletRequest req = attrs.getRequest();
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        return req.getRemoteAddr();
    }

    private static String currentUserAgent() {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) return null;
        String ua = attrs.getRequest().getHeader("User-Agent");
        if (ua != null && ua.length() > 500) ua = ua.substring(0, 500);
        return ua;
    }
}
