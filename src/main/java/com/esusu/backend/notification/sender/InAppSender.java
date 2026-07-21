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
 * The in-app inbox sender.
 *
 * <p>Unlike PUSH/SMS/EMAIL where delivery is a call to an external
 * provider, IN_APP delivery is complete the moment the row is written
 * to {@code notifications}: the client renders the inbox by querying
 * the table. This sender therefore just stamps {@code sentAt} +
 * status=SENT and returns — the row persistence itself was the delivery.
 */
@Component
@Profile("!test")
public class InAppSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(InAppSender.class);

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.IN_APP;
    }

    @Override
    public void send(Notification notification) {
        notification.setSentAt(Instant.now());
        notification.setStatus(NotificationStatus.SENT);
        log.info("IN_APP delivery notificationId={} type={} userId={}",
                notification.getId(), notification.getType(), notification.getUser().getId());
    }
}
