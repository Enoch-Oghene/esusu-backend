package com.esusu.backend.loan.dto;

import jakarta.validation.constraints.Min;


public record LoanRepaymentRequestBody(

        @Min(value = 1, message = "installmentNumber must be at least 1")
        int installmentNumber
) {
}
