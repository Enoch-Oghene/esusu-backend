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
 * SMS sender — LOG-ONLY STUB for Phase 8.
 *
 * <p>Real Termii (or Monnify's SMS API) integration replaces the
 * {@link #send} body. Same logging + status transition pattern as
 * {@link PushSender} — the shape of the audit trail is identical
 * whether the underlying provider is a stub or real.
 */
@Component
@Profile("!test")
public class SmsSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(SmsSender.class);

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.SMS;
    }

    @Override
    public void send(Notification notification) {
        log.info("STUB_SMS notificationId={} userPhone={} type={} payload={}",
                notification.getId(),
                notification.getUser().getPhone(),
                notification.getType(),
                notification.getPayload());
        notification.setSentAt(Instant.now());
        notification.setStatus(NotificationStatus.SENT);
    }
}
