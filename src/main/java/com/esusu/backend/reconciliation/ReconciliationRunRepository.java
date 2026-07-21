package com.esusu.backend.reconciliation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, UUID> {

    /**
     * Recent runs first — the admin listing view's default. Paginated so
     * a long history doesn't overwhelm the client.
     */
    List<ReconciliationRun> findAllByOrderByStartedAtDesc(Pageable pageable);
}
