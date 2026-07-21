package com.esusu.backend.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Bridges Spring domain events to the notification pipeline.
 *
 * <p>Uses plain {@link EventListener} rather than
 * {@code @TransactionalEventListener(AFTER_COMMIT)} — the AFTER_COMMIT
 * approach fights Spring's transaction synchronization: at that phase
 * the outer transaction has committed at the DB level but its resources
 * are still bound to the thread, and a nested {@code @Transactional}
 * call (even with REQUIRES_NEW) hits enough edge-case behavior that
 * writes silently fail to persist. Using plain {@code @EventListener}
 * runs synchronously inside the business transaction, which means:
 * <ul>
 *   <li>Notification rows commit atomically with the business writes —
 *       if the business tx rolls back, no orphan notifications</li>
 *   <li>No transaction-boundary weirdness — the writes just happen in
 *       the ambient tx</li>
 *   <li>The tradeoff: an exception inside notify() rolls back the
 *       business tx. Guarded by try/catch around each channel iteration
 *       inside {@link NotificationService#notify}.</li>
 * </ul>
 */
@Component
@Profile("!test")
public class NotificationEventListener {

    private static final Logger log = LoggerFactory.getLogger(NotificationEventListener.class);

    private final NotificationService notifications;

    public NotificationEventListener(NotificationService notifications) {
        this.notifications = notifications;
        log.info("NotificationEventListener v2 (@EventListener in-tx) initialized");
    }

    @EventListener
    public void on(NotificationRequestedEvent event) {
        log.debug("NotificationEvent (in-tx) type={} userId={}",
                event.type(), event.recipientUserId());
        notifications.notify(event);
    }
}
