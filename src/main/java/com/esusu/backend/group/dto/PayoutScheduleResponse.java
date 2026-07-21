package com.esusu.backend.group.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record PayoutScheduleResponse(
        UUID groupId,
        LocalDate cycleStartDate,
        List<Slot> slots
) {

    public record Slot(
            int payoutOrder,
            UUID userId,
            LocalDate projectedPayoutDate
    ) {
    }
}
