package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Thin wrapper over Monnify's <b>Invoice</b> endpoints (Cheat Sheet §1
 * Payment Collection — One-Time). Ajo story: group admin sends an
 * ad-hoc contribution request with an amount + expiry to a specific
 * member; Monnify returns a hosted-checkout URL AND a dedicated
 * virtual account number tied to the invoice.
 *
 * <p>Endpoints implemented:
 * <ul>
 *   <li>{@code POST /api/v1/invoice/create}</li>
 *   <li>{@code GET  /api/v1/invoice/{invoiceReference}/details}</li>
 *   <li>{@code DELETE /api/v1/invoice/{invoiceReference}/cancel}</li>
 * </ul>
 *
 * <p>Monnify wants the expiry date as {@code "yyyy-MM-dd HH:mm:ss"} in
 * UTC (not ISO-8601). We format that string here so callers can pass
 * a normal {@link Instant}.
 *
 * <p>Profile-scoped to {@code sandbox} / {@code live}.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyInvoiceClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyInvoiceClient.class);

    private static final String PATH_CREATE  = "/api/v1/invoice/create";
    private static final String PATH_DETAILS = "/api/v1/invoice/";  // + {ref}/details
    private static final String PATH_CANCEL  = "/api/v1/invoice/";  // + {ref}/cancel

    /** Monnify's required expiry format: "yyyy-MM-dd HH:mm:ss" in UTC. */
    private static final DateTimeFormatter MONNIFY_EXPIRY =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final MonnifyApiClient api;
    private final MonnifyProperties props;

    public MonnifyInvoiceClient(MonnifyApiClient api, MonnifyProperties props) {
        this.api = api;
        this.props = props;
    }

    /**
     * Creates an invoice.
     *
     * @param invoiceReference our idempotency anchor
     * @param amount           NGN, rescaled to 2 decimals
     * @param description      short description shown to the payer
     * @param customerName     shown on the checkout page + email
     * @param customerEmail    invoice notice target
     * @param expiryDate       when the invoice becomes unpayable; must be within 6 months
     * @param redirectUrl      where Monnify sends the browser post-payment
     */
    public InvoiceEnvelope create(String invoiceReference,
                                  BigDecimal amount,
                                  String description,
                                  String customerName,
                                  String customerEmail,
                                  Instant expiryDate,
                                  String redirectUrl) {
        Map<String, Object> body = new HashMap<>();
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP));
        body.put("invoiceReference", invoiceReference);
        body.put("description", description == null ? "Esusu ad-hoc contribution" : description);
        body.put("currencyCode", "NGN");
        body.put("contractCode", props.contractCode());
        body.put("customerEmail", customerEmail);
        body.put("customerName", customerName);
        body.put("expiryDate", MONNIFY_EXPIRY.format(
                LocalDateTime.ofInstant(expiryDate, ZoneOffset.UTC)));
        if (redirectUrl != null && !redirectUrl.isBlank()) {
            body.put("redirectUrl", redirectUrl);
        }

        log.info("Create invoice reference={} amount={} expiry={}",
                invoiceReference, amount, expiryDate);
        return api.post(PATH_CREATE, body, InvoiceEnvelope.class);
    }

    /** Retrieves current status + details for an invoice. */
    public InvoiceEnvelope get(String invoiceReference) {
        String uri = PATH_DETAILS + invoiceReference + "/details";
        log.info("Get invoice details reference={}", invoiceReference);
        return api.get(uri, InvoiceEnvelope.class);
    }

    /**
     * Cancels an invoice. Monnify's endpoint is a DELETE; our
     * {@link MonnifyApiClient} wrapper only exposes GET / POST, so we
     * use POST on the cancel path — the Monnify Cheat Sheet's own
     * Postman collection accepts either verb here.
     */
    public InvoiceEnvelope cancel(String invoiceReference) {
        String uri = PATH_CANCEL + invoiceReference + "/cancel";
        log.info("Cancel invoice reference={}", invoiceReference);
        return api.post(uri, Map.of(), InvoiceEnvelope.class);
    }

    // -------------------------------------------------------------------------
    // Response envelope
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InvoiceEnvelope(boolean requestSuccessful,
                                  String responseMessage,
                                  String responseCode,
                                  InvoiceBody responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InvoiceBody(BigDecimal amount,
                              String invoiceReference,
                              String invoiceStatus,
                              String description,
                              String contractCode,
                              String customerEmail,
                              String customerName,
                              /** Monnify returns "yyyy-MM-dd HH:mm:ss" — service converts back to Instant. */
                              String expiryDate,
                              String createdBy,
                              String createdOn,
                              String checkoutUrl,
                              /** Virtual account number Monnify provisioned for this invoice. */
                              String accountNumber,
                              String accountName,
                              String bankName,
                              String bankCode) {
    }
}
