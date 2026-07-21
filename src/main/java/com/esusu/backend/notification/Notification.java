package com.esusu.backend.notification;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * One outbound notification attempt (spec §11).
 *
 * <p>Persistence-first pattern: a row is written before the provider call,
 * so we always have an audit trail of "we tried to notify user X about Y
 * via Z channel", even if the sender crashes mid-call. The status field
 * mutates PENDING → SENT / FAILED / DELIVERED as the outbound send progresses,
 * hence the {@code @Version} column for optimistic locking.
 *
 * <p>{@code payload} holds the fully-rendered message body (SMS text, push
 * JSON, email HTML) so the audit trail captures exactly what was — or would
 * have been — delivered. Templates live in the notification service; only
 * the resolved output lands here.
 */
@Entity
@Table(name = "notifications")
public class Notification extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 32)
    private NotificationType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 16)
    private NotificationChannel channel;

    /** Fully-rendered payload as sent to the provider. */
    @Column(name = "payload", nullable = false, columnDefinition = "text")
    private String payload;

    /** Populated when the provider accepts the send. Null while PENDING. */
    @Column(name = "sent_at")
    private Instant sentAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private NotificationStatus status = NotificationStatus.PENDING;

    /** Provider-supplied failure reason when {@code status = FAILED}. */
    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    /**
     * When the recipient marked this notification as read (via
     * {@code POST /notifications/{id}/mark-read}). Only populated for
     * {@link NotificationChannel#IN_APP} rows — external channels have
     * no client-side "read" signal in Phase 8's scope.
     */
    @Column(name = "read_at")
    private Instant readAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public NotificationType getType() { return type; }
    public void setType(NotificationType type) { this.type = type; }

    public NotificationChannel getChannel() { return channel; }
    public void setChannel(NotificationChannel channel) { this.channel = channel; }

    public String getPayload() { return payload; }
    public void setPayload(String payload) { this.payload = payload; }

    public Instant getSentAt() { return sentAt; }
    public void setSentAt(Instant sentAt) { this.sentAt = sentAt; }

    public NotificationStatus getStatus() { return status; }
    public void setStatus(NotificationStatus status) { this.status = status; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public Instant getReadAt() { return readAt; }
    public void setReadAt(Instant readAt) { this.readAt = readAt; }

    public long getVersion() { return version; }
}
