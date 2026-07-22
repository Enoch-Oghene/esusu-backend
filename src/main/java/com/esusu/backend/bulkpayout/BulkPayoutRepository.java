package com.esusu.backend.bulkpayout;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface BulkPayoutRepository extends JpaRepository<BulkPayout, UUID> {

    Optional<BulkPayout> findByBatchReference(String batchReference);

    Page<BulkPayout> findByGroupId(UUID groupId, Pageable pageable);
}
