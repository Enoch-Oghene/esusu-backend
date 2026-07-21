package com.esusu.backend.group.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

public record SetPayoutOrderRequest(
        @NotEmpty(message = "must include at least one member")
        @Valid
        List<Slot> slots
) {

    public record Slot(
            @NotNull UUID userId,
            @NotNull @Min(1) Integer payoutOrder
    ) {
    }
}
