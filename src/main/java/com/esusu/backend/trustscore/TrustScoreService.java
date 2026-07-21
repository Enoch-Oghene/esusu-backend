package com.esusu.backend.trustscore;

import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trust score orchestrator: writes {@link TrustScoreEvent} rows and keeps
 * the materialized {@code users.trust_score} column in sync.
 *
 * <p>Follows the same "materialized cache + append-only audit" pattern
 * as wallets ↔ ledger (Phase 6). The event table is truth; the column is
 * a fast-read denormalization. Reconciliation (later phase) compares the
 * two and flags drift.
 *
 * <p>Score deltas per event type — the canonical Phase 7 values, kept
 * here so they can evolve without a DB migration:
 * <ul>
 *   <li>ON_TIME_PAYMENT: +1 (contribution paid on/before due date)</li>
 *   <li>LATE_PAYMENT: -1 (contribution paid after due date, or loan repayment paid late)</li>
 *   <li>LOAN_APPROVED: +2 (creditworthiness signal)</li>
 *   <li>LOAN_REPAID: +10 (loan fully repaid — one-time bonus at completion)</li>
 *   <li>CONTRIBUTION_MISSED: -5 (missed cycle that never paid)</li>
 *   <li>CONTRIBUTION_CHARGEBACK: -10 (paid contribution reversed by Monnify)</li>
 *   <li>DEFAULT: -20 (loan defaulted)</li>
 *   <li>MANUAL_ADJUSTMENT: caller-supplied delta</li>
 * </ul>
 */
@Service
@Profile("!test")
public class TrustScoreService {

    private static final Logger log = LoggerFactory.getLogger(TrustScoreService.class);

    private final TrustScoreEventRepository events;
    private final UserRepository users;

    public TrustScoreService(TrustScoreEventRepository events, UserRepository users) {
        this.events = events;
        this.users = users;
    }

    /**
     * Applies an event with the canonical delta for its type. Both the
     * event row and the user's materialized score are updated in the
     * same transaction — if either fails, both roll back.
     */
    @Transactional
    public TrustScoreEvent apply(User user, TrustScoreEventType type, UUID sourceEntityId, String description) {
        return apply(user, type, defaultDeltaFor(type), sourceEntityId, description);
    }

    /**
     * Applies an event with a caller-supplied delta. Used for MANUAL_ADJUSTMENT
     * and for one-off overrides (e.g. a bonus at loan completion).
     */
    @Transactional
    public TrustScoreEvent apply(User user, TrustScoreEventType type, int delta,
                                 UUID sourceEntityId, String description) {
        TrustScoreEvent evt = new TrustScoreEvent();
        evt.setUser(user);
        evt.setEventType(type);
        evt.setScoreDelta(delta);
        evt.setSourceEntityId(sourceEntityId);
        evt.setDescription(description);
        events.save(evt);

        // Increment the materialized column atomically inside the same transaction.
        // @Version on User handles concurrent-write serialization.
        user.setTrustScore(user.getTrustScore() + delta);
        users.save(user);

        log.info("TrustScore event userId={} type={} delta={} newScore={} sourceId={}",
                user.getId(), type, delta, user.getTrustScore(), sourceEntityId);
        return evt;
    }

    private int defaultDeltaFor(TrustScoreEventType type) {
        return switch (type) {
            case ON_TIME_PAYMENT -> +1;
            case LATE_PAYMENT -> -1;
            case LOAN_APPROVED -> +2;
            case LOAN_REPAID -> +10;
            case CONTRIBUTION_MISSED -> -5;
            case CONTRIBUTION_CHARGEBACK -> -10;
            case DEFAULT -> -20;
            case MANUAL_ADJUSTMENT ->
                    throw new IllegalArgumentException(
                            "MANUAL_ADJUSTMENT requires an explicit delta - use apply(user,type,delta,...)");
        };
    }
}
