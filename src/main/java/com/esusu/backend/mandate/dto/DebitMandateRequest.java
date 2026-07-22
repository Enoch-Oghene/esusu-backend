package com.esusu.backend.mandate.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record DebitMandateRequest(

        @NotNull
        @DecimalMin(value = "50.00")
        BigDecimal amount,

        @Size(max = 255)
        String narration
) {
}
