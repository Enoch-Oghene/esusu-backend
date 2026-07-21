package com.esusu.backend.notification;

/**
 * Lifecycle status of a {@link Notification} record.
 *
 * <ul>
 *   <li>{@code PENDING} — queued for send but not yet handed to a provider.</li>
 *   <li>{@code SENT} — provider accepted the message. This is not the same
 *       as delivered; SMS/push receipts (where the provider supports them)
 *       flip the row to {@code DELIVERED}.</li>
 *   <li>{@code FAILED} — provider rejected the send, or all retries were
 *       exhausted. {@code failureReason} carries the provider's reason.</li>
 *   <li>{@code DELIVERED} — end-device confirmation, when available.</li>
 * </ul>
 */
public enum NotificationStatus {
    PENDING,
    SENT,
    FAILED,
    DELIVERED
}
