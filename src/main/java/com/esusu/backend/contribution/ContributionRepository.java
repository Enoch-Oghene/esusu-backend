package com.esusu.backend.contribution;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ContributionRepository extends JpaRepository<Contribution, UUID> {

    Page<Contribution> findByGroupId(UUID groupId, Pageable pageable);

    Page<Contribution> findByUserId(UUID userId, Pageable pageable);

    Optional<Contribution> findByMonnifyTransactionReference(String monnifyReference);

    /**
     * All contributions created inside a time window that carry a
     * Monnify transaction reference — the reconciliation candidate set.
     * Rows without a reference (e.g. still PENDING RESERVED_ACCOUNT
     * without a webhook yet) are skipped: there's nothing to compare
     * to upstream.
     */
    @Query("""
           SELECT c FROM Contribution c
           WHERE c.createdAt >= :start
             AND c.createdAt <  :end
             AND c.monnifyTransactionReference IS NOT NULL
           ORDER BY c.createdAt ASC
           """)
    List<Contribution> findForReconciliation(@Param("start") Instant start,
                                              @Param("end") Instant end,
                                              Pageable pageable);
}
