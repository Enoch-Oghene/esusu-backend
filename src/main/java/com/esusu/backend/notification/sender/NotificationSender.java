package com.esusu.backend.notification.sender;

import com.esusu.backend.notification.Notification;
import com.esusu.backend.notification.NotificationChannel;

/**
 * A channel-specific delivery strategy.
 *
 * <p>Every sender declares its {@link #channel()} and implements
 * {@link #send} against a pre-persisted {@link Notification} row.
 * The row exists in {@code PENDING} state before this method is
 * called; the implementation transitions it to {@code SENT} on
 * success or {@code FAILED} on error — the exact same lifecycle a
 * real provider integration will observe, so swapping stubs for
 * real senders (FCM, Termii, SendGrid) later is a one-line bean
 * replacement.
 *
 * <p>Phase 8 ships stubs for PUSH / SMS / EMAIL that log the message
 * and mark it {@code SENT} without hitting any external service. The
 * {@code IN_APP} sender is real: the row itself is the delivery.
 *
 * <p>Selection at dispatch time uses {@link #channel()} — the
 * {@code NotificationService} keeps a {@code Map<Channel, Sender>}
 * built at startup.
 */
public interface NotificationSender {

    NotificationChannel channel();

    /** Executes the send. Persistence of the returned status is caller-owned. */
    void send(Notification notification);
}
