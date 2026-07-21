package com.esusu.backend.group.dto;

import com.esusu.backend.group.GroupFrequency;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.group.GroupType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;


public record GroupSummary(
        UUID id,
        String name,
        GroupType type,
        UUID creatorId,
        BigDecimal contributionAmount,
        GroupFrequency frequency,
        LocalDate cycleStartDate,
        GroupStatus status,
        int memberCount
) {
}
