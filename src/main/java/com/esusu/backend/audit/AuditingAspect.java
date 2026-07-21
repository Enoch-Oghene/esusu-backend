package com.esusu.backend.audit;

import com.esusu.backend.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.util.UUID;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;


@Aspect
@Component
@Profile("!test")
public class AuditingAspect {

    private static final Logger log = LoggerFactory.getLogger(AuditingAspect.class);

    private final AuditService auditService;

    public AuditingAspect(AuditService auditService) {
        this.auditService = auditService;
    }

    @Around("@annotation(com.esusu.backend.audit.Auditable)")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        MethodSignature sig = (MethodSignature) pjp.getSignature();
        Method method = sig.getMethod();
        Auditable ann = method.getAnnotation(Auditable.class);
        String action = ann.action();
        String entityType = ann.entityType();

        UUID actorId = resolveActor();
        UUID entityIdFromArgs = firstUuidArg(pjp.getArgs());
        String ipAddress = currentIpAddress();
        String userAgent = currentUserAgent();

        try {
            Object result = pjp.proceed();
            UUID entityId = entityIdFromArgs != null ? entityIdFromArgs : idOfReturnValue(result);
            auditService.record(actorId, action, entityType, entityId,
                    "outcome=success", ipAddress, userAgent);
            return result;
        } catch (Throwable t) {
            auditService.record(actorId, action, entityType, entityIdFromArgs,
                    "outcome=failure; " + t.getClass().getSimpleName() + ": "
                            + safeMessage(t.getMessage()),
                    ipAddress, userAgent);
            throw t;
        }
    }

    private static UUID resolveActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser p) {
            return p.userId();
        }
        return null;
    }

    private static UUID firstUuidArg(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (a instanceof UUID u) return u;
        }
        return null;
    }

    private static UUID idOfReturnValue(Object result) {
        if (result == null) return null;
        try {
            Method m = result.getClass().getMethod("getId");
            Object id = m.invoke(result);
            if (id instanceof UUID u) return u;
        } catch (ReflectiveOperationException ignored) {
            // Return value doesn't expose getId — that's fine.
        }
        // Also handle record-style `id()` accessors (DTOs).
        try {
            Method m = result.getClass().getMethod("id");
            Object id = m.invoke(result);
            if (id instanceof UUID u) return u;
        } catch (ReflectiveOperationException ignored) {
            // Same — no accessor, no problem.
        }
        return null;
    }

    private static String currentIpAddress() {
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

    private static String safeMessage(String msg) {
        if (msg == null) return "";
        return msg.length() > 400 ? msg.substring(0, 400) : msg;
    }
}
