package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyRefundClient;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Local no-op stub for the Monnify Refund client. Simulates the happy
 * path: initiate returns IN_PROGRESS, get returns COMPLETED — so a
 * demo flow eventually resolves to a terminal state on requery.
 *
 * <p>Follows the bug #20 pattern (extends real client, calls
 * {@code super(null, null)}).
 */
@Component
@Profile("local")
public class LocalMonnifyRefundClient extends MonnifyRefundClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyRefundClient.class);

    private static final DateTimeFormatter MONNIFY_DATE_FMT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy hh:mm:ss a", Locale.ENGLISH);

    public LocalMonnifyRefundClient() {
        super(null, null);
        log.info("[LocalMonnifyStub] refund client active");
    }

    @Override
    public RefundEnvelope initiate(String refundReference,
                                   String transactionReference,
                                   BigDecimal refundAmount,
                                   String refundReason,
                                   String customerNote,
                                   String destinationAccountNumber,
                                   String destinationAccountBankCode) {
        BigDecimal safe = refundAmount == null ? BigDecimal.ZERO : refundAmount.setScale(2, RoundingMode.HALF_UP);
        RefundBody body = new RefundBody(
                refundReference,
                transactionReference,
                refundReason,
                customerNote,
                safe,
                "IN_PROGRESS",
                "PARTIAL_REFUND",
                "Refund submitted for processing",
                nowMonnify(),
                null
        );
        log.info("[LocalMonnifyStub] initiate refund refundReference={} amount={} -> IN_PROGRESS",
                refundReference, refundAmount);
        return new RefundEnvelope(true, "success", "0", body);
    }

    @Override
    public RefundEnvelope get(String refundReference) {
        // Simulate that by the time the caller polls, the refund is done.
        RefundBody body = new RefundBody(
                refundReference,
                null,
                null,
                null,
                BigDecimal.ZERO,
                "COMPLETED",
                "PARTIAL_REFUND",
                "Refund processed successfully.",
                nowMonnify(),
                nowMonnify()
        );
        return new RefundEnvelope(true, "success", "0", body);
    }

    @Override
    public RefundListEnvelope list(int pageSize, int pageNumber) {
        return new RefundListEnvelope(true, "success", "0",
                new RefundListBody(List.of(), true, 0, 0, pageSize, pageNumber));
    }

    private static String nowMonnify() {
        return MONNIFY_DATE_FMT.format(LocalDateTime.ofInstant(Instant.now(), ZoneId.of("UTC")));
    }
}
