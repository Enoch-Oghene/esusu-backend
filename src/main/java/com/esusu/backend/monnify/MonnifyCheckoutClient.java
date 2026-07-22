package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Thin wrapper over Monnify's <b>Init Transaction</b> endpoint, which
 * provisions a hosted-checkout URL for a single payment attempt.
 *
 * <p>Every call carries a caller-supplied {@code paymentReference} that
 * must be unique across our system — Monnify enforces uniqueness on
 * their side too, and our {@code contributions_monnify_ref_uk} partial
 * index enforces the same rule locally. Reusing a reference on retry
 * returns the ORIGINAL transaction (a Monnify feature that makes safe
 * retries possible).
 *
 * <p>The response includes a {@code checkoutUrl} the client redirects
 * to; Monnify handles card / bank / USSD / QR entry from that point and
 * fires a webhook when the payment resolves.
 *
 * <p>Endpoint path is at the top of the class so a docs revision only
 * requires editing here.
 *
 * <p>Profile-scoped to sandbox / live because it depends on
 * {@link MonnifyApiClient}.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyCheckoutClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyCheckoutClient.class);

    /** Monnify Init Transaction endpoint (Merchant Payments — as of Jan 2026 docs). */
    private static final String PATH_INIT_TRANSACTION = "/api/v1/merchant/transactions/init-transaction";
    private static final String PATH_CHARGE_TOKEN      = "/api/v1/merchant/cards/charge-card-token";

    private final MonnifyApiClient api;
    private final MonnifyProperties props;

    public MonnifyCheckoutClient(MonnifyApiClient api, MonnifyProperties props) {
        this.api = api;
        this.props = props;
    }

    /**
     * Initializes a hosted-checkout transaction. Returns the whole
     * envelope so callers can pull whatever they need (checkout URL,
     * transaction reference, etc.).
     *
     * @param paymentReference unique per contribution attempt; retries with
     *                         the same reference return the original transaction
     * @param amount           amount in NGN (paise-free — Monnify handles kobo internally)
     * @param customerName     shown on the hosted checkout page
     * @param customerEmail    shown on the hosted checkout page
     * @param description      shown as the payment description
     * @param redirectUrl      where Monnify sends the browser after payment
     */
    public InitTransactionEnvelope initTransaction(String paymentReference,
                                                   BigDecimal amount,
                                                   String customerName,
                                                   String customerEmail,
                                                   String description,
                                                   String redirectUrl) {
        Map<String, Object> body = new HashMap<>();
        // Monnify's Init Transaction validates amount as strictly <12>.<2> digits.
        // Our internal contribution_amount column is NUMERIC(19,4), so 5000.00
        // is persisted as 5000.0000 and would serialize as "5000.0000" - which
        // Monnify rejects with "numeric value out of bounds". Rescaling to 2
        // decimals here means every caller gets the right format for free.
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP));
        body.put("customerName", customerName);
        body.put("customerEmail", customerEmail);
        body.put("paymentReference", paymentReference);
        body.put("paymentDescription", description);
        body.put("currencyCode", "NGN");
        body.put("contractCode", props.contractCode());
        body.put("redirectUrl", redirectUrl);
        // paymentMethods left unset — Monnify defaults to enabling all channels
        // configured on the merchant contract, which is what we want.

        log.info("Init Transaction request paymentReference={} amount={}", paymentReference, amount);
        return api.post(PATH_INIT_TRANSACTION, body, InitTransactionEnvelope.class);
    }

    /**
     * Charges a previously-saved card token. First-tap payments still go
     * via {@link #initTransaction} — the checkout returns a {@code cardToken}
     * in its {@code cardDetails} block, which the caller persists (see
     * {@code SavedCard} in the domain layer). Subsequent one-tap payments
     * against the same card use this method.
     *
     * <p><b>Sandbox caveat:</b> Monnify requires PCI-DSS certification
     * before enabling this endpoint on live merchants; sandbox usage
     * needs an explicit activation email to {@code integrations@monnify.com}.
     * The {@code local} profile stub simulates SUCCESS so the demo flow
     * runs without waiting on activation.
     *
     * @param paymentReference our idempotency anchor
     * @param cardToken        Monnify token (looks like {@code MNFY_XXXX...})
     * @param amount           NGN, rescaled to 2dp
     * @param customerName     shown on the receipt
     * @param customerEmail    receipt target
     * @param description      shown as the payment description
     */
    public ChargeCardTokenEnvelope chargeCardToken(String paymentReference,
                                                   String cardToken,
                                                   BigDecimal amount,
                                                   String customerName,
                                                   String customerEmail,
                                                   String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("cardToken", cardToken);
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP));
        body.put("customerName", customerName);
        body.put("customerEmail", customerEmail);
        body.put("paymentReference", paymentReference);
        body.put("paymentDescription", description);
        body.put("currencyCode", "NGN");
        body.put("contractCode", props.contractCode());
        body.put("apiKey", props.apiKey());

        log.info("Charge Card Token request paymentReference={} amount={} tokenTail={}",
                paymentReference, amount, tail(cardToken));
        return api.post(PATH_CHARGE_TOKEN, body, ChargeCardTokenEnvelope.class);
    }

    private static String tail(String s) {
        if (s == null || s.length() < 4) return "****";
        return "****" + s.substring(s.length() - 4);
    }

    // -------------------------------------------------------------------------
    // Response envelope
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InitTransactionEnvelope(boolean requestSuccessful,
                                          String responseMessage,
                                          String responseCode,
                                          InitTransactionBody responseBody) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record InitTransactionBody(String transactionReference,
                                          String paymentReference,
                                          BigDecimal amount,
                                          String checkoutUrl,
                                          String merchantName) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChargeCardTokenEnvelope(boolean requestSuccessful,
                                          String responseMessage,
                                          String responseCode,
                                          ChargeCardTokenBody responseBody) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record ChargeCardTokenBody(String transactionReference,
                                          String paymentReference,
                                          BigDecimal amountPaid,
                                          BigDecimal totalPayable,
                                          BigDecimal settlementAmount,
                                          String paidOn,
                                          /** PAID / FAILED / OTP_AUTHORIZATION_REQUIRED */
                                          String paymentStatus,
                                          String paymentDescription,
                                          String paymentMethod) {
        }
    }
}
