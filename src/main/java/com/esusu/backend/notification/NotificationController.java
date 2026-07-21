package com.esusu.backend.notification;

import com.esusu.backend.security.AuthenticatedUser;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * User-facing notification endpoints.
 *
 * <ul>
 *   <li>{@code GET /users/me/notifications} — inbox, paginated. Default
 *       returns IN_APP-only ordered most-recent first. Query params
 *       {@code allChannels=true} broadens to all channels (useful for
 *       admin/debug clients); {@code unreadOnly=true} restricts to
 *       unread rows (backed by the partial index).</li>
 *   <li>{@code POST /users/me/notifications/{id}/mark-read} — stamps
 *       read_at on a single row.</li>
 *   <li>{@code POST /users/me/notifications/mark-all-read} — bulk-marks
 *       all IN_APP rows read in one SQL UPDATE.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/users/me/notifications")
@Profile("!test")
public class NotificationController {

    private final NotificationRepository repository;
    private final NotificationService service;

    public NotificationController(NotificationRepository repository, NotificationService service) {
        this.repository = repository;
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<NotificationResponse> list(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @RequestParam(defaultValue = "false") boolean allChannels,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @PageableDefault(size = 20) Pageable pageable) {
        // Explicit pageable without sort — the repository methods carry
        // their own OrderBy suffix, which conflicts with a client-supplied
        // sort. Copy just the page + size.
        Pageable p = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        Page<Notification> results;
        if (unreadOnly) {
            results = repository.findByUserIdAndChannelAndReadAtIsNullOrderByCreatedAtDesc(
                    caller.userId(), NotificationChannel.IN_APP, p);
        } else if (allChannels) {
            results = repository.findByUserIdOrderByCreatedAtDesc(caller.userId(), p);
        } else {
            results = repository.findByUserIdAndChannelOrderByCreatedAtDesc(
                    caller.userId(), NotificationChannel.IN_APP, p);
        }
        return results.map(NotificationController::toResponse);
    }

    @PostMapping("/{notificationId}/mark-read")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<Void> markRead(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID notificationId) {
        boolean ok = service.markRead(notificationId, caller.userId());
        return ok ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @PostMapping("/mark-all-read")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MarkAllReadResponse markAllRead(@AuthenticationPrincipal AuthenticatedUser caller) {
        int updated = service.markAllRead(caller.userId());
        return new MarkAllReadResponse(updated);
    }

    private static NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(
                n.getId(),
                n.getType(),
                n.getChannel(),
                n.getPayload(),
                n.getStatus(),
                n.getSentAt(),
                n.getReadAt(),
                n.getCreatedAt()
        );
    }

    public record NotificationResponse(
            UUID id,
            NotificationType type,
            NotificationChannel channel,
            String payload,
            NotificationStatus status,
            Instant sentAt,
            Instant readAt,
            Instant createdAt
    ) {}

    public record MarkAllReadResponse(int markedRead) {}
}
