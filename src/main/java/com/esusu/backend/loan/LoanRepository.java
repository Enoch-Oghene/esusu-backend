package com.esusu.backend.loan;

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
public interface LoanRepository extends JpaRepository<Loan, UUID> {

    Page<Loan> findByUserId(UUID userId, Pageable pageable);

    Page<Loan> findByGroupId(UUID groupId, Pageable pageable);

    Optional<Loan> findByMonnifyDisbursementReference(String monnifyReference);

    /**
     * Reconciliation candidate set (spec §12): loans disbursed inside
     * the window that have a Monnify disbursement reference to compare
     * against. Loans that never reached DISBURSED (e.g. still
     * PENDING_APPROVAL) have no reference, and skipping them keeps the
     * scan cheap.
     */
    @Query("""
           SELECT l FROM Loan l
           WHERE l.disbursedAt >= :start
             AND l.disbursedAt <  :end
             AND l.monnifyDisbursementReference IS NOT NULL
           ORDER BY l.disbursedAt ASC
           """)
    List<Loan> findForReconciliation(@Param("start") Instant start,
                                      @Param("end") Instant end,
                                      Pageable pageable);
}
