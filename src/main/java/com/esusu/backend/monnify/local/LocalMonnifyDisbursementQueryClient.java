package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyDisbursementQueryClient;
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
public class LocalMonnifyDisbursementQueryClient extends MonnifyDisbursementQueryClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyDisbursementQueryClient.class);

    public LocalMonnifyDisbursementQueryClient() {
        super(null);
        log.info("[LocalMonnifyStub] disbursement query client active");
    }

    @Override
    public Optional<DisbursementSummary> queryByReference(String reference) {
        log.debug("[LocalMonnifyStub] queryByReference={} -> empty (no upstream state under local)", reference);
        return Optional.empty();
    }

    /** Utility for stub tests / diagnostic tooling — produces a plausible-looking summary if one is ever needed. */
    static DisbursementSummary fakeSuccessSummary(String reference, BigDecimal amount) {
        return new DisbursementSummary(
                reference,
                "SUCCESS",
                amount,
                "Local stub disbursement",
                OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        );
    }
}
