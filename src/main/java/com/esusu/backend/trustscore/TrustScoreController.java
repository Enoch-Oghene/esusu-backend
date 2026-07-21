package com.esusu.backend.trustscore;

import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.trustscore.dto.TrustScoreResponse;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read the caller's trust score + recent history.
 *
 * <p>Current score comes from the materialized {@code users.trust_score}
 * column (Phase 6-style fast-read cache). Recent events come from the
 * append-only {@code trust_score_events} table in DESC order.
 */
@RestController
@RequestMapping("/api/v1/users/me/trust-score")
@Profile("!test")
public class TrustScoreController {

    private final UserRepository users;
    private final TrustScoreEventRepository events;

    public TrustScoreController(UserRepository users, TrustScoreEventRepository events) {
        this.users = users;
        this.events = events;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public TrustScoreResponse get(@AuthenticationPrincipal AuthenticatedUser caller,
                                  @RequestParam(defaultValue = "20") int limit) {
        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));
        List<TrustScoreResponse.TrustScoreEventDto> recent = events
                .findByUserIdOrderByCreatedAtDesc(caller.userId(), PageRequest.of(0, limit))
                .stream()
                .map(e -> new TrustScoreResponse.TrustScoreEventDto(
                        e.getId(),
                        e.getEventType(),
                        e.getScoreDelta(),
                        e.getSourceEntityId(),
                        e.getDescription(),
                        e.getCreatedAt()))
                .toList();
        return new TrustScoreResponse(u.getTrustScore(), recent);
    }
}
