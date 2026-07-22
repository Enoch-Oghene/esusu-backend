package com.esusu.backend.bill.dto;

import com.esusu.backend.bill.BillPaymentSource;
import com.esusu.backend.bill.BillPaymentStatus;
import com.esusu.backend.bill.BillerType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record BillPaymentResponse(
        UUID id,
        UUID userId,
        UUID groupId,
        BillPaymentSource paymentSource,
        BillerType billerType,
        String billerCode,
        String productCode,
        String customerReference,
        String customerName,
        BigDecimal amount,
        BillPaymentStatus status,
        String monnifyReference,
        String vendReference,
        /** Present when the biller returned one — for prepaid meters, an airtime credit ack, etc. */
        String deliveryToken,
        Instant validatedAt,
        Instant completedAt,
        String failureReason,
        Instant createdAt
) {
}
