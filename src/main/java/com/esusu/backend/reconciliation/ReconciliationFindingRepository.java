package com.esusu.backend.reconciliation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ReconciliationFindingRepository extends JpaRepository<ReconciliationFinding, UUID> {

    /**
     * All findings for a specific run, chronological. Used by the admin
     * "drill into a run" view.
     */
    List<ReconciliationFinding> findByRunIdOrderByDetectedAtAsc(UUID runId, Pageable pageable);

    /**
     * Unresolved findings across all runs, newest first. Backs the
     * "open findings" alert queue for operators.
     */
    List<ReconciliationFinding> findByResolvedAtIsNullOrderByDetectedAtDesc(Pageable pageable);
}
