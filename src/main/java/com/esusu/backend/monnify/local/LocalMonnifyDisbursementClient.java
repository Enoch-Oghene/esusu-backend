package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyDisbursementClient;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class LocalMonnifyDisbursementClient extends MonnifyDisbursementClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyDisbursementClient.class);

    static final String FAKE_TXN_PREFIX = "LOCAL-DISB-";
    static final String FAKE_PAYCODE_PREFIX = "PC";  // Monnify Paycodes are 12 digits; we mimic length

    public LocalMonnifyDisbursementClient() {
        super(null, null);
        log.info("[LocalMonnifyStub] disbursement client active");
    }

    @Override
    public SingleTransferEnvelope singleTransfer(String reference,
                                                 BigDecimal amount,
                                                 String destinationBankCode,
                                                 String destinationAccount,
                                                 String narration,
                                                 String sourceAccountNumber) {
        String txnRef = FAKE_TXN_PREFIX + reference;
        log.info("[LocalMonnifyStub] singleTransfer reference={} amount={} destination={}/{} -> SUCCESS",
                reference, amount, destinationBankCode, destinationAccount);

        SingleTransferEnvelope.SingleTransferBody body =
                new SingleTransferEnvelope.SingleTransferBody(
                        reference,
                        txnRef,
                        "SUCCESS",
                        amount == null ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP),
                        "Local Stub Recipient"
                );
        return new SingleTransferEnvelope(true, "success", "0", body);
    }

    @Override
    public PaycodeEnvelope createPaycode(String reference,
                                         BigDecimal amount,
                                         String beneficiary,
                                         String narration,
                                         String sourceAccountNumber) {
        // 10 random digits → 12-char total code, matching Monnify's Paycode shape closely enough
        // to smoke-test a caller that inspects code length.
        long tail = ThreadLocalRandom.current().nextLong(1_000_000_000L, 10_000_000_000L);
        String paycode = FAKE_PAYCODE_PREFIX + tail;
        log.info("[LocalMonnifyStub] createPaycode reference={} amount={} beneficiary={} -> {}",
                reference, amount, beneficiary, paycode);

        PaycodeEnvelope.PaycodeBody body = new PaycodeEnvelope.PaycodeBody(
                reference,
                paycode,
                amount == null ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP),
                "PENDING_PICKUP",
                beneficiary
        );
        return new PaycodeEnvelope(true, "success", "0", body);
    }

    @Override
    public BulkTransferEnvelope bulkTransfer(String batchReference,
                                             String title,
                                             String narration,
                                             String sourceAccountNumber,
                                             java.util.List<BulkItem> items,
                                             String onValidationFailure,
                                             int notificationInterval) {
        // Fake totals so the caller has plausible numbers to render in the UI.
        BigDecimal total = items.stream()
                .map(BulkItem::amount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BulkTransferEnvelope.BulkTransferBody body = new BulkTransferEnvelope.BulkTransferBody(
                batchReference,
                total,
                BigDecimal.ZERO,
                "COMPLETED",
                java.time.OffsetDateTime.now().toString(),
                items.size(),
                items.size(),
                0
        );
        log.info("[LocalMonnifyStub] bulkTransfer batchReference={} items={} -> COMPLETED",
                batchReference, items.size());
        return new BulkTransferEnvelope(true, "success", "0", body);
    }

    @Override
    public BulkTransferEnvelope bulkSummary(String batchReference) {
        // Terminal state on requery — matches the initiate stub above.
        BulkTransferEnvelope.BulkTransferBody body = new BulkTransferEnvelope.BulkTransferBody(
                batchReference,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                "COMPLETED",
                java.time.OffsetDateTime.now().toString(),
                0, 0, 0
        );
        return new BulkTransferEnvelope(true, "success", "0", body);
    }
}
