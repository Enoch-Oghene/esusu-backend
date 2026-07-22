package com.esusu.backend.bill.dto;

import com.esusu.backend.bill.BillPaymentSource;
import com.esusu.backend.bill.BillerType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * The "start-a-bill" request. Rolls together the biller-catalog picks
 * ({@code billerCode}, {@code productCode}) and the customer identifier
 * we're going to validate, plus the intended amount and payment source.
 *
 * <p>The server does the Monnify {@code validate-customer} call on this
 * request and returns a {@link BillPaymentResponse} in state
 * {@code VALIDATED} (or throws with the biller's reason on invalid ID).
 * The client then calls {@code POST /bills/{id}/vend} to actually charge.
 *
 * <p>{@code groupId} is required if and only if
 * {@code paymentSource == GROUP_WALLET}; the service layer enforces this
 * and it's also enforced by the DB CHECK constraint added in V19.
 */
public record ValidateBillRequest(

        @NotNull
        BillerType billerType,

        @NotBlank
        String billerCode,

        @NotBlank
        String productCode,

        /** Meter number, phone (E.164 or local 080…), decoder smart-card ID, etc. */
        @NotBlank
        String customerReference,

        @NotNull
        @DecimalMin(value = "50.00", message = "Amount must be at least ₦50")
        BigDecimal amount,

        @NotNull
        BillPaymentSource paymentSource,

        /** Required when {@code paymentSource == GROUP_WALLET}; ignored otherwise. */
        UUID groupId
) {
}
