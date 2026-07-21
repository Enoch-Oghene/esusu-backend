package com.esusu.backend.group.dto;

import com.esusu.backend.group.GroupFrequency;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.group.GroupType;
import com.esusu.backend.group.GroupVisibility;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record GroupResponse(
        UUID id,
        String name,
        GroupType type,
        UUID creatorId,
        BigDecimal contributionAmount,
        GroupFrequency frequency,
        LocalDate cycleStartDate,
        GroupStatus status,
        GroupVisibility visibility,
        Integer minTrustScore,
        boolean allowsInternationalContributions,
        BigDecimal targetAmount,
        LocalDate targetDate,
        List<MembershipResponse> members,
        Instant createdAt
) {
}
