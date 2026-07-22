package com.esusu.backend.offlinepayin;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface OfflinePaymentTokenRepository extends JpaRepository<OfflinePaymentToken, UUID> {

    /** The verify callback's primary lookup. Composite uniqueness enforced by V27. */
    Optional<OfflinePaymentToken> findByMonnifyProductCodeAndPaymentRecipientId(
            String monnifyProductCode, String paymentRecipientId);

    List<OfflinePaymentToken> findByUserIdOrderByCreatedAtDesc(UUID userId);
}
