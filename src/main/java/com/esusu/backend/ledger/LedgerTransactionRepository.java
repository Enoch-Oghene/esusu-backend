package com.esusu.backend.ledger;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;


@Repository
public interface LedgerTransactionRepository extends JpaRepository<LedgerTransaction, UUID> {

    List<LedgerTransaction> findBySourceEntityTypeAndSourceEntityId(
            LedgerSourceType type, UUID sourceEntityId);

    Page<LedgerTransaction> findBySourceEntityTypeAndSourceEntityIdIn(
            LedgerSourceType type, List<UUID> sourceIds, Pageable pageable);
}
