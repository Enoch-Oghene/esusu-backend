package com.esusu.backend.notification;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * JPA repository for {@link Notification}. Access paths tuned for the
 * two dominant read patterns: "give me my in-app inbox" (all channels
 * or IN_APP-only, chronological or unread) and "look up the row we
 * just wrote so we can transition its status."
 */
@Repository
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    /** Full inbox: all channels, most-recent first. */
    Page<Notification> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    /** IN_APP-only view. Common client default. */
    Page<Notification> findByUserIdAndChannelOrderByCreatedAtDesc(
            UUID userId, NotificationChannel channel, Pageable pageable);

    /** Unread IN_APP entries — backed by {@code notifications_user_unread_idx}. */
    Page<Notification> findByUserIdAndChannelAndReadAtIsNullOrderByCreatedAtDesc(
            UUID userId, NotificationChannel channel, Pageable pageable);

    /**
     * Bulk mark-read: stamps every IN_APP notification for the user that
     * isn't already read. Returns the count. Using a single UPDATE avoids
     * loading N rows into memory just to set a timestamp on each.
     */
    @Modifying
    @Query("""
        UPDATE Notification n
        SET n.readAt = :now
        WHERE n.user.id = :userId
          AND n.channel = com.esusu.backend.notification.NotificationChannel.IN_APP
          AND n.readAt IS NULL
        """)
    int markAllReadForUser(@Param("userId") UUID userId, @Param("now") java.time.Instant now);
}
