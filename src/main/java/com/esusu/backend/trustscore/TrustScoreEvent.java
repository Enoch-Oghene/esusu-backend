package com.esusu.backend.trustscore;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * Append-only delta to a user's trust score (§3, §9).
 *
 * <p>The current {@code trust_score} on {@link User} is the running sum of
 * every event's {@code scoreDelta} for that user. This table is the audit
 * source of truth — never delete or mutate rows. Corrections come as a new
 * {@code MANUAL_ADJUSTMENT} event with the opposite delta, not by editing
 * history.
 *
 * <p>{@code scoreDelta} is a signed integer: negative values represent
 * penalties (missed contributions, defaults), positive values represent
 * rewards (on-time payments, loan repaid on schedule).
 *
 * <p>{@code sourceEntityId} points polymorphically at the domain row that
 * caused the delta (Contribution, Loan, LoanRepayment, Payout). No FK
 * because the target table varies — this mirrors the same pattern used on
 * {@link com.esusu.backend.ledger.LedgerTransaction}.
 */
@Entity
@Table(name = "trust_score_events")
public class TrustScoreEvent extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 32)
    private TrustScoreEventType eventType;

    /** Signed delta applied to the user's running trust score. Negative for penalties. */
    @Column(name = "score_delta", nullable = false)
    private int scoreDelta;

    /**
     * The domain row that caused this event — a Contribution, Loan,
     * LoanRepayment, or Payout ID depending on {@code eventType}. Nullable
     * because {@code MANUAL_ADJUSTMENT} events aren't tied to a specific
     * transaction.
     */
    @Column(name = "source_entity_id")
    private UUID sourceEntityId;

    /** Human-readable reason — required for MANUAL_ADJUSTMENT, optional otherwise. */
    @Column(name = "description", length = 512)
    private String description;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public TrustScoreEventType getEventType() { return eventType; }
    public void setEventType(TrustScoreEventType eventType) { this.eventType = eventType; }

    public int getScoreDelta() { return scoreDelta; }
    public void setScoreDelta(int scoreDelta) { this.scoreDelta = scoreDelta; }

    public UUID getSourceEntityId() { return sourceEntityId; }
    public void setSourceEntityId(UUID sourceEntityId) { this.sourceEntityId = sourceEntityId; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
