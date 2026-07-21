package com.esusu.backend.audit;

import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


@Service
@Profile("!test")
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditLogRepository repo;
    private final UserRepository users;

    public AuditService(AuditLogRepository repo, UserRepository users) {
        this.repo = repo;
        this.users = users;
    }

    /**
     * Writes one audit row in a fresh transaction. Called from
     * {@link AuditingAspect}. All arguments except {@code action} and
     * {@code entityType} may be null.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(UUID actorId,
                       String action,
                       String entityType,
                       UUID entityId,
                       String metadata,
                       String ipAddress,
                       String userAgent) {
        try {
            AuditLog row = new AuditLog();
            if (actorId != null) {
                User u = users.findById(actorId).orElse(null);
                row.setActor(u);
            }
            row.setAction(action);
            row.setEntityType(entityType);
            row.setEntityId(entityId != null ? entityId : new UUID(0L, 0L));
            row.setMetadata(metadata);
            row.setIpAddress(ipAddress);
            row.setUserAgent(userAgent);
            repo.save(row);
        } catch (Exception e) {
            // Audit is best-effort. Never propagate.
            log.warn("Failed to write audit row action={} entityType={} entityId={}: {}",
                    action, entityType, entityId, e.getMessage());
        }
    }
}
