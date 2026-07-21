package com.esusu.backend.group.dto;

import com.esusu.backend.group.MembershipRole;
import com.esusu.backend.group.MembershipStatus;
import java.time.Instant;
import java.util.UUID;

public record MembershipResponse(
        UUID membershipId,
        UUID userId,
        MembershipRole role,
        MembershipStatus status,
        Integer payoutOrder,
        Instant joinedAt
) {
}
