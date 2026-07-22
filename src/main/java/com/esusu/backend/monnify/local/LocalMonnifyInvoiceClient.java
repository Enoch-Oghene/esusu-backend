package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyInvoiceClient;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * No-op stub for {@code local} profile. Returns canned invoice
 * envelopes so the wizard works locally without Monnify creds.
 */
@Component
@Profile("local")
public class LocalMonnifyInvoiceClient extends MonnifyInvoiceClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyInvoiceClient.class);

    static final String FAKE_CHECKOUT_PREFIX = "https://sandbox.sdk.monnify.com/checkout/LOCAL-INV-";

    public LocalMonnifyInvoiceClient() {
        super(null, null);
        log.info("[LocalMonnifyStub] invoice client active");
    }

    @Override
    public InvoiceEnvelope create(String invoiceReference,
                                  BigDecimal amount,
                                  String description,
                                  String customerName,
                                  String customerEmail,
                                  Instant expiryDate,
                                  String redirectUrl) {
        BigDecimal safe = amount == null ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP);
        String checkoutUrl = FAKE_CHECKOUT_PREFIX + invoiceReference;
        // 10-digit NUBAN in the 9000000000 range so it's obviously a stub.
        long nuban = 9_000_000_000L + ThreadLocalRandom.current().nextLong(0, 100_000_000L);
        String accountNumber = String.valueOf(nuban);

        InvoiceBody body = new InvoiceBody(
                safe,
                invoiceReference,
                "PENDING",
                description,
                "LOCAL_CONTRACT",
                customerEmail,
                customerName,
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                        .format(LocalDateTime.ofInstant(expiryDate, ZoneOffset.UTC)),
                "LOCAL_MK",
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                        .format(LocalDateTime.ofInstant(Instant.now(), ZoneOffset.UTC)),
                checkoutUrl,
                accountNumber,
                invoiceReference,
                "Providus Bank (Local Stub)",
                "101"
        );
        log.info("[LocalMonnifyStub] create invoice ref={} amount={} -> {}",
                invoiceReference, amount, checkoutUrl);
        return new InvoiceEnvelope(true, "success", "0", body);
    }

    @Override
    public InvoiceEnvelope get(String invoiceReference) {
        // Deterministic "still pending" — real webhooks / diagnostics
        // are what transition an invoice to PAID in this app.
        InvoiceBody body = new InvoiceBody(
                BigDecimal.ZERO,
                invoiceReference,
                "PENDING",
                "Local stub invoice",
                "LOCAL_CONTRACT",
                null, null, null, null, null,
                FAKE_CHECKOUT_PREFIX + invoiceReference,
                null, null, null, null
        );
        return new InvoiceEnvelope(true, "success", "0", body);
    }

    @Override
    public InvoiceEnvelope cancel(String invoiceReference) {
        InvoiceBody body = new InvoiceBody(
                BigDecimal.ZERO,
                invoiceReference,
                "CANCELLED",
                "Local stub invoice",
                "LOCAL_CONTRACT",
                null, null, null, null, null,
                null, null, null, null, null
        );
        log.info("[LocalMonnifyStub] cancel invoice ref={} -> CANCELLED", invoiceReference);
        return new InvoiceEnvelope(true, "success", "0", body);
    }
}
