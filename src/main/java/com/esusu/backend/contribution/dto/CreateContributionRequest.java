package com.esusu.backend.contribution.dto;

import com.esusu.backend.contribution.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;

public record CreateContributionRequest(

        @NotNull
        PaymentMethod paymentMethod,

        /** Nullable — service defaults to next-due if not supplied. */
        LocalDate dueDate,

        /**
         * Nullable. Only used when {@code paymentMethod == CARD_TOKEN} —
         * if left null the service falls back to the caller's default
         * saved card.
         */
        UUID savedCardId
) {
}
