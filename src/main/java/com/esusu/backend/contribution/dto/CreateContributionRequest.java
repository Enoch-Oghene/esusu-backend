package com.esusu.backend.contribution.dto;

import com.esusu.backend.contribution.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

public record CreateContributionRequest(

        @NotNull
        PaymentMethod paymentMethod,

        /** Nullable — service defaults to next-due if not supplied. */
        LocalDate dueDate
) {
}
