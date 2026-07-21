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
 * Email sender — LOG-ONLY STUB for Phase 8. Real SendGrid / Postmark /
 * SES integration swaps in via a {@link #send} body change.
 *
 * <p>Note that the user record doesn't currently carry an email column
 * (Phase 3 signup is phone-only); the stub logs the user id in lieu of
 * an address. When email addresses land in the user model, the send call
 * reads {@code user.getEmail()} at delivery time — no schema change here.
 */
@Component
@Profile("!test")
public class EmailSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(EmailSender.class);

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public void send(Notification notification) {
        log.info("STUB_EMAIL notificationId={} userId={} type={} payload={}",
                notification.getId(),
                notification.getUser().getId(),
                notification.getType(),
                notification.getPayload());
        notification.setSentAt(Instant.now());
        notification.setStatus(NotificationStatus.SENT);
    }
}
