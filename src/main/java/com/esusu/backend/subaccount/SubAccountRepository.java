package com.esusu.backend.subaccount;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface SubAccountRepository extends JpaRepository<SubAccount, UUID> {

    Optional<SubAccount> findByMonnifySubAccountCode(String monnifySubAccountCode);

    @Query("SELECT s FROM SubAccount s WHERE s.group.id = :groupId AND s.deletedAt IS NULL ORDER BY s.createdAt")
    List<SubAccount> findActiveByGroupId(@Param("groupId") UUID groupId);

    @Query("SELECT s FROM SubAccount s WHERE s.user.id = :userId AND s.deletedAt IS NULL ORDER BY s.createdAt")
    List<SubAccount> findActiveByUserId(@Param("userId") UUID userId);
}
