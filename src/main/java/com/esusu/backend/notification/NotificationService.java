package com.esusu.backend.notification;

import com.esusu.backend.notification.sender.NotificationSender;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Notification orchestration: for each event, create one row per
 * channel (IN_APP always, plus PUSH / SMS / EMAIL by default in
 * Phase 8), then dispatch each to its channel-specific sender.
 *
 * <p>Delivery model:
 * <ul>
 *   <li>{@code IN_APP} dispatch is synchronous inside the calling
 *       transaction — the row itself IS the delivery, and clients
 *       reading the inbox immediately after the triggering action
 *       should see it.</li>
 *   <li>PUSH / SMS / EMAIL dispatch runs on Spring's async executor
 *       via {@link #dispatchAsync}. This is the swap seam for the
 *       future RabbitMQ producer/consumer split — replacing this
 *       method's body with a {@code RabbitTemplate.convertAndSend}
 *       call moves the fanout onto a broker without touching any
 *       upstream code.</li>
 * </ul>
 *
 * <p>Preference registry is deferred: Phase 8 always dispatches to
 * every channel. When user preferences land, they gate which channel
 * rows get created up front — the dispatcher itself stays unchanged.
 */
@Service
@Profile("!test")
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notifications;
    private final UserRepository users;
    private final Map<NotificationChannel, NotificationSender> senders;

    public NotificationService(NotificationRepository notifications,
                               UserRepository users,
                               List<NotificationSender> senderBeans) {
        this.notifications = notifications;
        this.users = users;
        Map<NotificationChannel, NotificationSender> byChannel = new EnumMap<>(NotificationChannel.class);
        for (NotificationSender s : senderBeans) {
            byChannel.put(s.channel(), s);
        }
        this.senders = byChannel;
        log.info("NotificationService v2 (in-tx) wired senders: {}", byChannel.keySet());
    }

    /**
     * Fans out a business event into per-channel notification rows.
     * Called synchronously from {@code NotificationEventListener} inside
     * the business transaction — writes commit atomically with the
     * business changes. See {@code NotificationEventListener}'s javadoc
     * for the rationale (short version: {@code AFTER_COMMIT} +
     * {@code @Transactional} triggers Spring transaction-boundary bugs
     * that silently drop writes).
     */
    @Transactional
    public void notify(NotificationRequestedEvent event) {
        User u = users.findById(event.recipientUserId()).orElse(null);
        if (u == null) {
            log.warn("Notification event for missing user {} - dropping", event.recipientUserId());
            return;
        }
        String rendered = NotificationRenderer.render(event.type(), event.context());
        log.info("Notify start type={} userId={} rendered='{}'", event.type(), u.getId(), rendered);

        // One row per channel. IN_APP is sent synchronously right here
        // (immediate inbox visibility). External channels get PENDING
        // rows now and are dispatched asynchronously.
        for (NotificationChannel channel : NotificationChannel.values()) {
            NotificationSender sender = senders.get(channel);
            if (sender == null) {
                log.warn("No sender for channel {} - skipping", channel);
                continue;
            }

            try {
                Notification n = new Notification();
                n.setUser(u);
                n.setType(event.type());
                n.setChannel(channel);
                n.setPayload(rendered);
                n.setStatus(NotificationStatus.PENDING);
                Notification saved = notifications.save(n);
                log.info("Notification row saved id={} channel={} userId={}",
                        saved.getId(), channel, u.getId());

                if (channel == NotificationChannel.IN_APP) {
                    sender.send(saved);
                    notifications.save(saved);
                } else {
                    dispatchAsync(saved.getId());
                }
            } catch (Exception e) {
                // Log + continue — one channel's failure must not block the others.
                log.warn("Notification channel {} failed for userId={}: {}",
                        channel, u.getId(), e.toString());
            }
        }
        log.info("Notify done type={} userId={}", event.type(), u.getId());
    }

    /**
     * Async fanout to an external-channel sender. Runs on Spring's
     * default {@code TaskExecutor}. Swap this method's body for a
     * broker publish (e.g. {@code rabbitTemplate.convertAndSend(...)}
     * with the notification id) when moving to a full producer/consumer
     * split.
     *
     * <p>Marked {@code @Async} so the caller's transaction commits
     * before this runs — the sender then re-loads the row in its own
     * transaction, avoiding cross-thread entity sharing.
     */
    @Async
    public void dispatchAsync(UUID notificationId) {
        Notification n = notifications.findById(notificationId).orElse(null);
        if (n == null) {
            log.warn("Async dispatch: notification {} not found - dropping", notificationId);
            return;
        }
        NotificationSender sender = senders.get(n.getChannel());
        if (sender == null) {
            log.warn("Async dispatch: no sender for channel {} on notification {}",
                    n.getChannel(), notificationId);
            return;
        }
        try {
            sender.send(n);
        } catch (Exception e) {
            log.warn("Sender {} failed for notification {}: {}",
                    n.getChannel(), notificationId, e.getMessage());
            n.setStatus(NotificationStatus.FAILED);
            n.setFailureReason(truncate(e.getMessage(), 512));
        }
        notifications.save(n);
    }

    /** Marks a single IN_APP row read; caller-scoped in the controller. */
    @Transactional
    public boolean markRead(UUID notificationId, UUID callerId) {
        Notification n = notifications.findById(notificationId).orElse(null);
        if (n == null || !n.getUser().getId().equals(callerId)) {
            return false;
        }
        if (n.getReadAt() == null) {
            n.setReadAt(Instant.now());
            notifications.save(n);
        }
        return true;
    }

    @Transactional
    public int markAllRead(UUID callerId) {
        return notifications.markAllReadForUser(callerId, Instant.now());
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
