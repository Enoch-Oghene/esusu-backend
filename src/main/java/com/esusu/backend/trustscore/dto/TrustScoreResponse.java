package com.esusu.backend.trustscore.dto;

import com.esusu.backend.trustscore.TrustScoreEventType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read shape for {@code GET /api/v1/users/me/trust-score}.
 *
 * <p>Materialized score comes from {@code users.trust_score}; recent
 * events are the top-N from {@code trust_score_events} in DESC order.
 */
public record TrustScoreResponse(
        int currentScore,
        List<TrustScoreEventDto> recentEvents
) {
    public record TrustScoreEventDto(
            UUID id,
            TrustScoreEventType eventType,
            int scoreDelta,
            UUID sourceEntityId,
            String description,
            Instant createdAt
    ) {
    }
}
