package com.esusu.backend.audit;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;


@Entity
@Table(name = "audit_logs")
public class AuditLog extends BaseEntity {

    /** Null for system actions (scheduled jobs, webhook handlers, cron reconciliation). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private User actor;

    /** Service method name or event key — e.g. "PayoutService.approve", "USER_SUSPENDED". */
    @Column(name = "action", nullable = false, length = 128)
    private String action;

    /** JPA entity / domain class touched — e.g. "Payout", "Contribution", "User". */
    @Column(name = "entity_type", nullable = false, length = 64)
    private String entityType;

    /** Primary key of the touched row. Polymorphic across every audited table. */
    @Column(name = "entity_id", nullable = false)
    private UUID entityId;

    @Column(name = "metadata", columnDefinition = "text")
    private String metadata;

    /** Source IP of the acting request. IPv6 fits comfortably in 64 chars. */
    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    public User getActor() { return actor; }
    public void setActor(User actor) { this.actor = actor; }

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }

    public String getEntityType() { return entityType; }
    public void setEntityType(String entityType) { this.entityType = entityType; }

    public UUID getEntityId() { return entityId; }
    public void setEntityId(UUID entityId) { this.entityId = entityId; }

    public String getMetadata() { return metadata; }
    public void setMetadata(String metadata) { this.metadata = metadata; }

    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }

    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }
}
