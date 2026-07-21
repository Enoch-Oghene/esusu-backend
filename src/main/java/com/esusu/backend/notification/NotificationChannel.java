package com.esusu.backend.notification;

/**
 * Delivery channel for a {@link Notification}. Every notification is
 * dispatched to one channel — an event that "reaches the user via
 * push AND SMS" is stored as two rows, one per channel, so the audit
 * trail captures each delivery attempt independently.
 *
 * <p>Phase 8 additions:
 * <ul>
 *   <li>{@code IN_APP} — the in-app inbox rendered by
 *       {@code GET /users/me/notifications}. Only IN_APP rows carry a
 *       {@code readAt} timestamp; other channels have no client-side
 *       "read" signal.</li>
 * </ul>
 */
public enum NotificationChannel {
    IN_APP,
    PUSH,
    SMS,
    EMAIL
}
