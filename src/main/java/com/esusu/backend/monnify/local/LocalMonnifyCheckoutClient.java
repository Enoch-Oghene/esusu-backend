package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyCheckoutClient;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class LocalMonnifyCheckoutClient extends MonnifyCheckoutClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyCheckoutClient.class);

    /** Prefix on every fake reference — searchable in logs / DB when triaging. */
    static final String FAKE_TXN_PREFIX = "LOCAL-TXN-";

    /** Fake checkout URL. Deliberately obvious so nobody clicks it in a real browser. */
    static final String FAKE_CHECKOUT_URL = "http://localhost:8080/local-stub/checkout/";

    public LocalMonnifyCheckoutClient() {
        super(null, null);
        log.info("[LocalMonnifyStub] checkout client active");
    }

    @Override
    public InitTransactionEnvelope initTransaction(String paymentReference,
                                                   BigDecimal amount,
                                                   String customerName,
                                                   String customerEmail,
                                                   String description,
                                                   String redirectUrl) {
        String txnRef = FAKE_TXN_PREFIX + UUID.randomUUID();
        log.info("[LocalMonnifyStub] initTransaction paymentReference={} amount={} -> txnRef={}",
                paymentReference, amount, txnRef);

        InitTransactionEnvelope.InitTransactionBody body =
                new InitTransactionEnvelope.InitTransactionBody(
                        txnRef,
                        paymentReference,
                        amount == null ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP),
                        FAKE_CHECKOUT_URL + txnRef,
                        "Esusu (Local Stub)"
                );
        return new InitTransactionEnvelope(true, "success", "0", body);
    }

    @Override
    public ChargeCardTokenEnvelope chargeCardToken(String paymentReference,
                                                   String cardToken,
                                                   BigDecimal amount,
                                                   String customerName,
                                                   String customerEmail,
                                                   String description) {
        String txnRef = FAKE_TXN_PREFIX + "TOKEN-" + UUID.randomUUID();
        BigDecimal safe = amount == null ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP);
        log.info("[LocalMonnifyStub] chargeCardToken paymentReference={} amount={} -> PAID",
                paymentReference, amount);
        ChargeCardTokenEnvelope.ChargeCardTokenBody body =
                new ChargeCardTokenEnvelope.ChargeCardTokenBody(
                        txnRef,
                        paymentReference,
                        safe,
                        safe,
                        safe,  // no fee locally
                        java.time.OffsetDateTime.now().toString(),
                        "PAID",
                        description,
                        "CARD"
                );
        return new ChargeCardTokenEnvelope(true, "success", "0", body);
    }
}
