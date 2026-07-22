package com.esusu.backend.mandate;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MandateDebitRepository extends JpaRepository<MandateDebit, UUID> {

    Optional<MandateDebit> findByPaymentReference(String paymentReference);

    Optional<MandateDebit> findByContributionId(UUID contributionId);
}
