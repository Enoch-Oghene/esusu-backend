package com.esusu.backend.refund;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface RefundRepository extends JpaRepository<Refund, UUID> {

    Optional<Refund> findByRefundReference(String refundReference);

    /** Reverse-lookup: any refunds against this Monnify txn ref? */
    List<Refund> findByTransactionReference(String transactionReference);

    Page<Refund> findByGroupId(UUID groupId, Pageable pageable);

    List<Refund> findByContributionId(UUID contributionId);
}
