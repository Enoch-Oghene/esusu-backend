package com.esusu.backend.notification.sender;

import com.esusu.backend.notification.Notification;
import com.esusu.backend.notification.NotificationChannel;
import com.esusu.backend.notification.NotificationStatus;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Push notification sender — LOG-ONLY STUB for Phase 8.
 *
 * <p>Real FCM integration is a one-file swap: replace this class's
 * {@link #send} body with an actual {@code FirebaseMessaging.send(...)}
 * call and inject Firebase credentials. The stub logs the message in a
 * clearly-marked format so audit-log tailing during smoke tests confirms
 * the pipeline is firing correctly.
 *
 * <p>The row status transition (PENDING → SENT) mirrors what real FCM
 * would produce on an accepted send.
 */
@Component
@Profile("!test")
public class PushSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(PushSender.class);

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.PUSH;
    }

    @Override
    public void send(Notification notification) {
        log.info("STUB_PUSH notificationId={} userId={} type={} payload={}",
                notification.getId(),
                notification.getUser().getId(),
                notification.getType(),
                notification.getPayload());
        notification.setSentAt(Instant.now());
        notification.setStatus(NotificationStatus.SENT);
    }
}
