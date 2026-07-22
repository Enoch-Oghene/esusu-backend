package com.esusu.backend.mandate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DirectDebitMandateRepository extends JpaRepository<DirectDebitMandate, UUID> {

    /** The caller's mandate history, newest-first. */
    Page<DirectDebitMandate> findByUserId(UUID userId, Pageable pageable);

    /**
     * The caller's single ACTIVATED mandate — the one we'd debit for a
     * DIRECT_DEBIT contribution. There should be at most one per user;
     * partial index on the table backs this cheaply.
     */
    Optional<DirectDebitMandate> findFirstByUserIdAndStatus(UUID userId, MandateStatus status);

    /** Idempotency lookup on our merchant reference. */
    Optional<DirectDebitMandate> findByMerchantReference(String merchantReference);

    Optional<DirectDebitMandate> findByMonnifyMandateCode(String monnifyMandateCode);

    List<DirectDebitMandate> findByUserIdAndStatusIn(UUID userId, List<MandateStatus> statuses);
}
