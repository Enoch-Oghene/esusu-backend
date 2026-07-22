package com.esusu.backend.paymentlink;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PaymentLinkRepository extends JpaRepository<PaymentLink, UUID> {

    Optional<PaymentLink> findByPublicSlug(String publicSlug);

    Page<PaymentLink> findByGroupId(UUID groupId, Pageable pageable);
}
