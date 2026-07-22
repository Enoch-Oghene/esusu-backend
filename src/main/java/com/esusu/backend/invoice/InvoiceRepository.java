package com.esusu.backend.invoice;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    Optional<Invoice> findByInvoiceReference(String invoiceReference);

    /** For the "invoices sent to me" list — a member sees invoices addressed to them. */
    Page<Invoice> findByRecipientId(UUID recipientId, Pageable pageable);

    /** For the group admin's view — every invoice they've issued in the group. */
    Page<Invoice> findByGroupId(UUID groupId, Pageable pageable);
}
