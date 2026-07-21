package com.esusu.backend.user;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * JPA repository for {@link ReservedAccount}.
 *
 * <p>Access paths:
 * <ul>
 *   <li>{@link #findActiveByGroupId} — the ACTIVE reserved account for a group,
 *       matching the {@code reserved_accounts_one_active_per_group_uk} partial index</li>
 *   <li>{@link #findActiveByUserId} — the ACTIVE reserved account for a user</li>
 *   <li>{@link #findByAccountNumber} — reverse lookup by virtual account number
 *       (used by the webhook receiver in Phase 9)</li>
 * </ul>
 */
@Repository
public interface ReservedAccountRepository extends JpaRepository<ReservedAccount, UUID> {

    Optional<ReservedAccount> findByGroupIdAndStatus(UUID groupId, ReservedAccountStatus status);

    Optional<ReservedAccount> findByUserIdAndStatus(UUID userId, ReservedAccountStatus status);

    Optional<ReservedAccount> findByAccountNumber(String accountNumber);

    default Optional<ReservedAccount> findActiveByGroupId(UUID groupId) {
        return findByGroupIdAndStatus(groupId, ReservedAccountStatus.ACTIVE);
    }

    default Optional<ReservedAccount> findActiveByUserId(UUID userId) {
        return findByUserIdAndStatus(userId, ReservedAccountStatus.ACTIVE);
    }
}
