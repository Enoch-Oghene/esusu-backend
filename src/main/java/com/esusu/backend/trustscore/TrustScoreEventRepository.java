package com.esusu.backend.trustscore;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * JPA repository for {@link TrustScoreEvent} — the append-only ledger
 * of score deltas.
 *
 * <p>{@code trust_score_events_user_created_idx} covers the primary read
 * pattern (most recent events for a user), matching what the
 * {@code /users/me/trust-score} endpoint returns.
 */
@Repository
public interface TrustScoreEventRepository extends JpaRepository<TrustScoreEvent, UUID> {

    Page<TrustScoreEvent> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);
}
