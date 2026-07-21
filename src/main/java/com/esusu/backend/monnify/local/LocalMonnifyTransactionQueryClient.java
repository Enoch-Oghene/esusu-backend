package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyTransactionQueryClient;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class LocalMonnifyTransactionQueryClient extends MonnifyTransactionQueryClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyTransactionQueryClient.class);

    public LocalMonnifyTransactionQueryClient() {
        super(null);
        log.info("[LocalMonnifyStub] transaction query client active");
    }

    @Override
    public Optional<TransactionSummary> queryByPaymentReference(String paymentReference) {
        log.debug("[LocalMonnifyStub] queryByPaymentReference={} -> empty", paymentReference);
        return Optional.empty();
    }

    /** Utility for tests / tooling that ever needs a synthesized PAID summary. */
    static TransactionSummary fakePaidSummary(String paymentReference, BigDecimal amount) {
        return new TransactionSummary(
                "LOCAL-TXN-" + paymentReference,
                paymentReference,
                "PAID",
                amount,
                amount,
                OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        );
    }
}
