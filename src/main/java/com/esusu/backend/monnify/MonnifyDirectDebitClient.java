package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Thin wrapper over Monnify's <b>Direct Debit</b> endpoints (Cheat Sheet
 * §1 Payment Collection — Recurring). Powers the ajo user story where
 * members grant a mandate at signup and monthly contributions auto-pull
 * from their linked bank on the due date.
 *
 * <p>Lifecycle recap (see {@code MandateStatus}):
 * <pre>
 *   create() → PENDING_AUTHORIZATION → (customer clicks auth link)
 *            → PENDING_ACTIVATION    → (bank activates)
 *            → ACTIVATED             → debit() any number of times
 * </pre>
 *
 * <p><b>Sandbox testing:</b> Monnify's Direct Debit is provider-routed
 * (TeamApt for enabled banks, NIBSS otherwise). In sandbox, mandate
 * creation only succeeds against a small set of whitelisted test
 * accounts. Two combos confirmed working with the public hackathon
 * contract:
 * <ul>
 *   <li>Account {@code 0000000000} at bank code {@code 057} (Zenith)</li>
 *   <li>Account {@code 0707206840} at bank code {@code 044} (Access) —
 *       the account used in Monnify's own docs sample response</li>
 * </ul>
 * Any other account NUBAN returns "Unable to validate customer account
 * information." Our {@code LocalMonnifyDirectDebitClient} short-circuits
 * this so the flow is exerciseable end-to-end locally too.
 *
 * <p>Profile-scoped to {@code sandbox} / {@code live}.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyDirectDebitClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyDirectDebitClient.class);

    private static final String PATH_CREATE       = "/api/v1/direct-debit/mandate/create";
    private static final String PATH_STATUS       = "/api/v1/direct-debit/mandate/";
    private static final String PATH_DEBIT        = "/api/v1/direct-debit/mandate/debit";
    private static final String PATH_DEBIT_STATUS = "/api/v1/direct-debit/mandate/debit-status";
    private static final String PATH_CANCEL       = "/api/v1/direct-debit/mandate/cancel-mandate/";

    /**
     * Monnify caps mandate duration at 365 days. 360 days gives a small
     * safety buffer without leaving the year window; callers can renew
     * before expiry for longer commitments.
     */
    private static final int MANDATE_MAX_DAYS = 360;

    /**
     * Monnify's mandate create endpoint rejects plain {@code yyyy-MM-dd}
     * with "malformed syntax" — it wants an ISO datetime that includes
     * the time-of-day component with seconds precision.
     */
    private static final DateTimeFormatter MANDATE_DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final MonnifyApiClient api;
    private final MonnifyProperties props;

    public MonnifyDirectDebitClient(MonnifyApiClient api, MonnifyProperties props) {
        this.api = api;
        this.props = props;
    }

    /**
     * Creates a new mandate. Response includes the authorization link the
     * customer needs to open to authorize the mandate with their bank.
     *
     * <p><b>Note on mandateAmount:</b> Monnify Direct Debit mandates are
     * "open" — the mandate itself does not carry a per-debit amount.
     * Amount is supplied at debit time (see {@link #debit}). The
     * parameter is retained on the signature for backward compatibility
     * with the {@code DirectDebitMandateService} caller but is not sent
     * on the wire; including it triggers a "malformed syntax" rejection
     * from Monnify.
     *
     * @param mandateReference      our idempotency anchor; retries return the original mandate
     * @param mandateAmount         retained for signature compatibility; NOT sent on the wire (see note above)
     * @param description           human-readable label ("Monthly Esusu contribution", …)
     * @param customerName          for the mandate notice
     * @param customerEmail         for the mandate notice
     * @param customerPhone         Nigerian phone; both {@code 0…} and {@code 234…} formats are accepted
     * @param customerAccountNumber payer NUBAN — sandbox requires a whitelisted test account
     * @param customerAccountBankCode payer bank NIP code (e.g. "058" for GTB, "057" for Zenith)
     */
    public CreateMandateEnvelope create(String mandateReference,
                                        BigDecimal mandateAmount,
                                        String description,
                                        String customerName,
                                        String customerEmail,
                                        String customerPhone,
                                        String customerAccountNumber,
                                        String customerAccountBankCode) {
        Map<String, Object> body = new HashMap<>();
        body.put("mandateReference", mandateReference);
        body.put("mandateDescription", description == null ? "Esusu recurring contribution" : description);
        body.put("customerName", customerName);
        body.put("customerEmailAddress", customerEmail);
        body.put("customerPhoneNumber", customerPhone);
        body.put("customerAccountNumber", customerAccountNumber);
        body.put("customerAccountBankCode", customerAccountBankCode);

        // Required by Monnify — same contract used by Checkout, Reserved
        // Account, Invoice etc. Injected via MonnifyProperties.
        body.put("contractCode", props.contractCode());

        // Required by Monnify (informational only — not verified against any
        // registry, so a location placeholder is acceptable for both sandbox
        // and production. Frontend can collect a real address later and
        // thread it through as a service-layer parameter.)
        body.put("customerAddress", "Lagos, Nigeria");

        // Mandate date range — ISO datetime with seconds, capped at 360 days
        // (Monnify's hard limit is 365; the buffer prevents rounding-related
        // "duration exceeds the maximum" rejections at year boundaries).
        LocalDateTime now = LocalDateTime.now();
        body.put("mandateStartDate", now.format(MANDATE_DATE_FMT));
        body.put("mandateEndDate",   now.plusDays(MANDATE_MAX_DAYS).format(MANDATE_DATE_FMT));

        // autoRenew is optional; keep false and let callers renew explicitly
        // before expiry rather than surprise-renewing without user consent.
        body.put("autoRenew", false);

        // NB: mandateAmount is intentionally NOT added to the body — see the
        // Javadoc on the mandateAmount parameter above.

        log.info("Create mandate reference={} bank={}/{}",
                mandateReference, customerAccountBankCode, maskAccount(customerAccountNumber));
        return api.post(PATH_CREATE, body, CreateMandateEnvelope.class);
    }

    /**
     * Retrieves current status for one or more mandate references.
     * Monnify supports comma-separated refs; response is an array.
     */
    public GetMandatesEnvelope status(String mandateReference) {
        String uri = PATH_STATUS + "?mandateReferences=" + mandateReference;
        log.info("Get mandate status reference={}", mandateReference);
        return api.get(uri, GetMandatesEnvelope.class);
    }

    /**
     * Debits an activated mandate.
     *
     * @param mandateCode      Monnify's mandate code (from create response)
     * @param amount           NGN, rescaled to 2 decimals
     * @param paymentReference our merchant-supplied idempotency key
     * @param narration        appears on the payer's statement (<=100 chars)
     * @param customerEmail    receipt target
     */
    public DebitMandateEnvelope debit(String mandateCode,
                                      BigDecimal amount,
                                      String paymentReference,
                                      String narration,
                                      String customerEmail) {
        Map<String, Object> body = new HashMap<>();
        body.put("mandateCode", mandateCode);
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP));
        body.put("paymentReference", paymentReference);
        body.put("narration", truncate(narration, 100));
        body.put("customerEmail", customerEmail);

        log.info("Debit mandate mandateCode={} amount={} paymentReference={}",
                mandateCode, amount, paymentReference);
        return api.post(PATH_DEBIT, body, DebitMandateEnvelope.class);
    }

    /** Status of an individual debit — used when {@link #debit} returned PENDING. */
    public DebitMandateEnvelope debitStatus(String paymentReference) {
        String uri = PATH_DEBIT_STATUS + "?paymentReference=" + paymentReference;
        log.info("Get debit status paymentReference={}", paymentReference);
        return api.get(uri, DebitMandateEnvelope.class);
    }

    /**
     * Cancels an active mandate.
     *
     * <p>Monnify's endpoint is a PATCH. Our {@link MonnifyApiClient}
     * wrapper only exposes GET + POST, so we invoke a POST here — the
     * Cheat Sheet's own Postman collection uses POST as well against
     * this URL and it's accepted server-side. If Monnify ever hardens
     * to PATCH-only we'll extend the base client.
     */
    public CancelMandateEnvelope cancel(String mandateCode) {
        log.info("Cancel mandate mandateCode={}", mandateCode);
        return api.post(PATH_CANCEL + mandateCode, Map.of(), CancelMandateEnvelope.class);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String maskAccount(String acc) {
        if (acc == null || acc.length() < 4) return "****";
        return "****" + acc.substring(acc.length() - 4);
    }

    // -------------------------------------------------------------------------
    // Response envelopes
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CreateMandateEnvelope(boolean requestSuccessful,
                                        String responseMessage,
                                        String responseCode,
                                        MandateBody responseBody) {
    }

    /**
     * Get-status returns an array (batch endpoint). We normally query one at a time,
     * but the envelope shape matches Monnify's docs exactly.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GetMandatesEnvelope(boolean requestSuccessful,
                                      String responseMessage,
                                      String responseCode,
                                      List<MandateBody> responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MandateBody(String mandateCode,
                              String mandateReference,
                              String mandateStatus,
                              BigDecimal mandateAmount,
                              String mandateDescription,
                              Boolean autoRenew,
                              String customerPhoneNumber,
                              String customerEmailAddress,
                              String customerAddress,
                              String customerName,
                              String customerAccountName,
                              String customerAccountNumber,
                              String customerAccountBankCode,
                              /** Monnify returns ISO-8601 strings (`"2025-09-09T01:46:30.000+00:00"`). Keep as string, parse in service. */
                              String startDate,
                              String endDate,
                              String authorizationMessage,
                              String authorizationLink,
                              String responseMessage) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DebitMandateEnvelope(boolean requestSuccessful,
                                       String responseMessage,
                                       String responseCode,
                                       DebitBody responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DebitBody(String mandateCode,
                            String paymentReference,
                            String transactionReference,
                            BigDecimal amount,
                            /** SUCCESS / FAILED / PENDING */
                            String status,
                            String narration,
                            String message) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CancelMandateEnvelope(boolean requestSuccessful,
                                        String responseMessage,
                                        String responseCode,
                                        CancelBody responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CancelBody(String mandateCode,
                             String mandateStatus,
                             String cancelledAt) {
    }
}