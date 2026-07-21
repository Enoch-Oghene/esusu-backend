package com.esusu.backend.notification;

import java.util.Map;
import java.util.UUID;

/**
 * Domain event fired by services when a notification-worthy business
 * event occurs (contribution paid, loan approved, payout completed, etc).
 *
 * <p>One event class covers every notification type — differentiation
 * happens via {@link #type()} and the {@code context} map that carries
 * type-specific parameters for template rendering. Alternative approach
 * would be one event class per notification type; that's more type-safe
 * but explodes the class count for no meaningful safety win in a
 * template-driven notification pipeline.
 *
 * <p>Events are published inside the business transaction and consumed
 * by {@code NotificationEventListener} using
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)} — so if the
 * business transaction rolls back, no notification fires. Crucial for
 * avoiding "your loan is approved" messages when the approval itself
 * didn't commit.
 *
 * @param recipientUserId who to notify
 * @param type            drives template selection + row.type
 * @param sourceEntityId  optional — the loan / contribution / payout id
 * @param context         template variables (amount, group name, etc.)
 */
public record NotificationRequestedEvent(
        UUID recipientUserId,
        NotificationType type,
        UUID sourceEntityId,
        Map<String, String> context
) {
    /** Convenience overload for context-less events. */
    public NotificationRequestedEvent(UUID recipientUserId, NotificationType type, UUID sourceEntityId) {
        this(recipientUserId, type, sourceEntityId, Map.of());
    }
}
