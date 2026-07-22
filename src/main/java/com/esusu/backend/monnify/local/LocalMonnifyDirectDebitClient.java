package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyDirectDebitClient;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * No-op stub for the {@code local} profile. Simulates the mandate
 * lifecycle:
 *  - Create returns PENDING_AUTHORIZATION with a fake auth link.
 *  - Status returns ACTIVATED once the caller has "waited a bit"
 *    (we simulate this by immediately returning ACTIVATED so the
 *    demo flow doesn't stall).
 *  - Debit always returns SUCCESS.
 *
 * <p>Follows bug #20's stub pattern: extends the real client and
 * calls {@code super(null, null)} so Spring can wire this bean under
 * the {@code local} profile without needing Monnify credentials.
 */
@Component
@Profile("local")
public class LocalMonnifyDirectDebitClient extends MonnifyDirectDebitClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyDirectDebitClient.class);

    static final String FAKE_MANDATE_PREFIX = "LOCAL-MTDD-";
    static final String FAKE_TXN_PREFIX     = "LOCAL-DDDEBIT-";
    static final String FAKE_AUTH_LINK      = "https://mandate-verification.local.test/?sessionId=";

    public LocalMonnifyDirectDebitClient() {
        super(null, null);
        log.info("[LocalMonnifyStub] direct debit client active");
    }

    @Override
    public CreateMandateEnvelope create(String mandateReference,
                                        BigDecimal mandateAmount,
                                        String description,
                                        String customerName,
                                        String customerEmail,
                                        String customerPhone,
                                        String customerAccountNumber,
                                        String customerAccountBankCode) {
        String mandateCode = FAKE_MANDATE_PREFIX + UUID.randomUUID();
        String sessionId = UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();

        // Return PENDING_AUTHORIZATION so the frontend renders the "click
        // the auth link" step at least once. A follow-up status() will
        // flip to ACTIVATED — matches how customers would interact with
        // a real mandate flow.
        MandateBody body = new MandateBody(
                mandateCode,
                mandateReference,
                "PENDING_AUTHORIZATION",
                mandateAmount == null ? BigDecimal.ZERO : mandateAmount.setScale(2, RoundingMode.HALF_UP),
                description,
                false,
                customerPhone,
                customerEmail,
                null,
                customerName,
                customerName + " (Local Stub)",
                customerAccountNumber,
                customerAccountBankCode,
                now.toString(),
                now.plus(365, ChronoUnit.DAYS).toString(),
                "Please use activation link to authenticate the mandate.",
                FAKE_AUTH_LINK + sessionId,
                "Mandate is awaiting customer authorization"
        );
        log.info("[LocalMonnifyStub] create mandate ref={} mandateCode={} -> PENDING_AUTHORIZATION",
                mandateReference, mandateCode);
        return new CreateMandateEnvelope(true, "success", "0", body);
    }

    @Override
    public GetMandatesEnvelope status(String mandateReference) {
        // Return ACTIVATED so the frontend can proceed to a debit demo.
        // We synthesise a mandateCode from the reference to keep the
        // shape realistic — the service correlates on the reference so
        // an "unknown code" isn't a problem.
        String mandateCode = FAKE_MANDATE_PREFIX + mandateReference;
        Instant now = Instant.now();
        MandateBody body = new MandateBody(
                mandateCode,
                mandateReference,
                "ACTIVATED",
                new BigDecimal("100000.00"),
                "Local Stub — auto-activated",
                false,
                null, null, null,
                "Local Stub Customer",
                "Local Stub Customer",
                "0000000000",
                "50515",
                now.minus(1, ChronoUnit.HOURS).toString(),
                now.plus(365, ChronoUnit.DAYS).toString(),
                null,
                null,
                "Mandate is active"
        );
        log.info("[LocalMonnifyStub] status ref={} -> ACTIVATED", mandateReference);
        return new GetMandatesEnvelope(true, "success", "0", List.of(body));
    }

    @Override
    public DebitMandateEnvelope debit(String mandateCode,
                                      BigDecimal amount,
                                      String paymentReference,
                                      String narration,
                                      String customerEmail) {
        BigDecimal safe = amount == null ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP);
        DebitBody body = new DebitBody(
                mandateCode,
                paymentReference,
                FAKE_TXN_PREFIX + paymentReference,
                safe,
                "SUCCESS",
                narration,
                "Debit completed"
        );
        log.info("[LocalMonnifyStub] debit mandateCode={} amount={} paymentReference={} -> SUCCESS",
                mandateCode, amount, paymentReference);
        return new DebitMandateEnvelope(true, "success", "0", body);
    }

    @Override
    public DebitMandateEnvelope debitStatus(String paymentReference) {
        // We don't simulate PENDING → SUCCESS transitions locally; return
        // SUCCESS on every requery so the caller resolves quickly.
        DebitBody body = new DebitBody(
                null,
                paymentReference,
                FAKE_TXN_PREFIX + paymentReference,
                BigDecimal.ZERO,
                "SUCCESS",
                "",
                "Debit completed"
        );
        return new DebitMandateEnvelope(true, "success", "0", body);
    }

    @Override
    public CancelMandateEnvelope cancel(String mandateCode) {
        CancelBody body = new CancelBody(mandateCode, "CANCELLED", Instant.now().toString());
        log.info("[LocalMonnifyStub] cancel mandateCode={} -> CANCELLED", mandateCode);
        return new CancelMandateEnvelope(true, "success", "0", body);
    }
}
