package com.esusu.backend.bill;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface BillPaymentRepository extends JpaRepository<BillPayment, UUID> {

    /** For the "My bills" list (personal + group bills the caller initiated). */
    Page<BillPayment> findByUserId(UUID userId, Pageable pageable);

    /** For the group-scoped bills view — every bill funded by the group wallet. */
    Page<BillPayment> findByGroupId(UUID groupId, Pageable pageable);

    /**
     * Idempotency lookup on our merchant-supplied vend reference. Paired
     * with the {@code bill_payments_vend_ref_uk} unique partial index so
     * a retry on the same reference returns the original row rather than
     * a 500 on a constraint violation.
     */
    Optional<BillPayment> findByVendReference(String vendReference);

    /** Looked up by the (future) Monnify webhook handler when it eventually lands. */
    Optional<BillPayment> findByMonnifyReference(String monnifyReference);
}
