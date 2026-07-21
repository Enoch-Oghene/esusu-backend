package com.esusu.backend.group;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;


@Repository
public interface GroupMembershipRepository extends JpaRepository<GroupMembership, UUID> {

    Optional<GroupMembership> findByGroupIdAndUserId(UUID groupId, UUID userId);

    /** All memberships in a group, regardless of status. Used for admin views and history. */
    List<GroupMembership> findByGroupId(UUID groupId);

    /** Only ACTIVE and PENDING memberships — used by the payout-order flow (PENDING must not be included there, service filters further). */
    List<GroupMembership> findByGroupIdAndStatusIn(UUID groupId, List<MembershipStatus> statuses);

    /** All groups a user has ever been part of; caller filters by status. */
    List<GroupMembership> findByUserId(UUID userId);

    boolean existsByGroupIdAndUserIdAndStatus(UUID groupId, UUID userId, MembershipStatus status);
}
