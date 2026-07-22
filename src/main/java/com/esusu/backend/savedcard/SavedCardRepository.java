package com.esusu.backend.savedcard;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface SavedCardRepository extends JpaRepository<SavedCard, UUID> {

    @Query("SELECT c FROM SavedCard c WHERE c.user.id = :userId AND c.deletedAt IS NULL ORDER BY c.isDefault DESC, c.createdAt DESC")
    List<SavedCard> findActiveByUserId(@Param("userId") UUID userId);

    @Query("SELECT c FROM SavedCard c WHERE c.user.id = :userId AND c.isDefault = TRUE AND c.deletedAt IS NULL")
    Optional<SavedCard> findDefaultForUser(@Param("userId") UUID userId);

    Optional<SavedCard> findByUserIdAndMonnifyCardTokenAndDeletedAtIsNull(UUID userId, String monnifyCardToken);
}
