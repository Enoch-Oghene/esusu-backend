package com.esusu.backend.payout;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * JPA repository for {@link Payout}.
 *
 * <p>Phase 6 access paths:
 * <ul>
 *   <li>{@link #findByGroupId} — group payout history (paginated)</li>
 *   <li>{@link #findByRecipientUserId} — my payouts across all groups</li>
 *   <li>{@link #findByMonnifyTransferReference} — reverse lookup for the
 *       Monnify webhook receiver in Phase 9</li>
 *   <li>{@link #findScheduledDueOnOrBefore} — the scheduled-job entry point
 *       for finding payouts ready to execute</li>
 * </ul>
 *
 * <p>Phase 10 adds {@link #findForReconciliation} — bounded scan of
 * payouts with a non-null Monnify reference for the nightly
 * reconciliation job.
 */
@Repository
public interface PayoutRepository extends JpaRepository<Payout, UUID> {

    Page<Payout> findByGroupId(UUID groupId, Pageable pageable);

    Page<Payout> findByRecipientUserId(UUID recipientUserId, Pageable pageable);

    Optional<Payout> findByMonnifyTransferReference(String monnifyReference);

    /**
     * Returns SCHEDULED payouts whose {@code scheduled_date} has arrived —
     * the input to the payout execution job. Bounded scan on
     * {@code payouts_status_scheduled_idx}.
     */
    List<Payout> findByStatusAndScheduledDateLessThanEqual(PayoutStatus status, LocalDate cutoff);

    List<Payout> findByGroupIdAndStatus(UUID groupId, PayoutStatus status);

    /**
     * Reconciliation candidate set (spec §12): payouts created inside the
     * window that have a Monnify transfer reference to compare against.
     */
    @Query("""
           SELECT p FROM Payout p
           WHERE p.createdAt >= :start
             AND p.createdAt <  :end
             AND p.monnifyTransferReference IS NOT NULL
           ORDER BY p.createdAt ASC
           """)
    List<Payout> findForReconciliation(@Param("start") Instant start,
                                        @Param("end") Instant end,
                                        Pageable pageable);
}
