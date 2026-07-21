package com.esusu.backend.loan.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;


public record LoanRequestBody(

        @NotNull
        @DecimalMin(value = "100.00", message = "Loan principal must be at least 100 NGN")
        BigDecimal amount,

        @Min(value = 1, message = "termMonths must be at least 1")
        @Max(value = 12, message = "termMonths must be at most 12")
        int termMonths,

        String purpose
) {
}
