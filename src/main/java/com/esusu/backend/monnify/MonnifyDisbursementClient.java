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
 * Thin wrapper over Monnify's <b>Single Transfer</b> and <b>Paycode</b>
 * endpoints from the Disbursements API.
 *
 * <p>Two disbursement mechanisms, one client. Choice is per-payout —
 * the caller decides based on whether the recipient has a linked bank
 * account. If they do, we prefer {@link #singleTransfer} (direct credit
 * to their bank). If they don't, {@link #createPaycode} produces a
 * 12-digit code they can cash out at any Moniepoint agent — spec §6
 * calls this out for unbanked recipients.
 *
 * <p>Same 2-decimal amount normalization as {@link MonnifyCheckoutClient}:
 * Monnify's numeric validation is strict, and our internal
 * {@code NUMERIC(19,4)} storage would otherwise serialize with too much
 * precision.
 *
 * <p>Endpoint paths as constants — a Monnify docs revision only needs
 * one edit here.
 *
 * <p>Profile-scoped to {@code sandbox} / {@code live}.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyDisbursementClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyDisbursementClient.class);

    private static final String PATH_SINGLE_TRANSFER = "/api/v2/disbursements/single";
    private static final String PATH_PAYCODE_CREATE  = "/api/v1/disbursements/single/paycode";
    private static final String PATH_BULK_TRANSFER   = "/api/v2/disbursements/batch";
    /** Batch-level summary (aggregate). Docs URL: /api/v2/disbursements/bulk/summary?reference= */
    private static final String PATH_BULK_SUMMARY    = "/api/v2/disbursements/bulk/summary";

    private final MonnifyApiClient api;
    private final MonnifyProperties props;

    public MonnifyDisbursementClient(MonnifyApiClient api, MonnifyProperties props) {
        this.api = api;
        this.props = props;
    }

    /**
     * Direct bank credit. {@code sourceAccountNumber} is the merchant's
     * disbursement wallet, resolved from the Monnify dashboard on
     * onboarding.
     *
     * @param reference             our unique idempotency anchor; DB constraint
     *                              {@code payouts_monnify_ref_uk} prevents reuse
     * @param amount                NGN, rescaled internally to 2 decimals
     * @param destinationBankCode   NIP bank code (e.g. "035" for Wema)
     * @param destinationAccount    10-digit account number
     * @param narration             shown on the recipient's statement (<= 100 chars)
     * @param sourceAccountNumber   merchant's disbursement wallet number
     */
    public SingleTransferEnvelope singleTransfer(String reference,
                                                 BigDecimal amount,
                                                 String destinationBankCode,
                                                 String destinationAccount,
                                                 String narration,
                                                 String sourceAccountNumber) {
        Map<String, Object> body = new HashMap<>();
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP));
        body.put("reference", reference);
        body.put("narration", truncate(narration, 100));
        body.put("destinationBankCode", destinationBankCode);
        body.put("destinationAccountNumber", destinationAccount);
        body.put("currency", "NGN");
        body.put("sourceAccountNumber", sourceAccountNumber);

        log.info("Single Transfer request reference={} amount={} destination={}/{}",
                reference, amount, destinationBankCode, destinationAccount);
        return api.post(PATH_SINGLE_TRANSFER, body, SingleTransferEnvelope.class);
    }

    /**
     * Creates a Paycode — a 12-digit cash pickup code. The recipient
     * collects it at any Moniepoint agent (or partner network) using
     * a phone number Monnify already knows.
     *
     * @param reference    unique idempotency anchor
     * @param amount       NGN
     * @param beneficiary  recipient's phone (E.164)
     * @param narration    on the payout note
     * @param sourceAccountNumber merchant's disbursement wallet
     */
    public PaycodeEnvelope createPaycode(String reference,
                                         BigDecimal amount,
                                         String beneficiary,
                                         String narration,
                                         String sourceAccountNumber) {
        Map<String, Object> body = new HashMap<>();
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP));
        body.put("reference", reference);
        body.put("narration", truncate(narration, 100));
        body.put("beneficiary", beneficiary);
        body.put("currency", "NGN");
        body.put("sourceAccountNumber", sourceAccountNumber);

        log.info("Paycode request reference={} amount={} beneficiary={}", reference, amount, beneficiary);
        return api.post(PATH_PAYCODE_CREATE, body, PaycodeEnvelope.class);
    }

    /**
     * Fires N transfers in a single call. Batch is atomic on Monnify's
     * side to the extent controlled by {@code onValidationFailure}: with
     * {@code "CONTINUE"}, per-item validation failures are skipped and
     * the rest proceed; with {@code "BREAK"}, the whole batch aborts on
     * the first failure. We default callers to {@code "CONTINUE"}
     * because ajo bulk payouts don't want one bad row to strand the
     * whole month's distribution.
     *
     * @param batchReference   our idempotency anchor for the whole batch
     * @param title            display title on Monnify's dashboard
     * @param narration        batch-wide narration; individual items can override
     * @param sourceAccountNumber merchant disbursement wallet
     * @param items            per-recipient rows (each is one wire on Monnify's side)
     * @param onValidationFailure "CONTINUE" or "BREAK"
     * @param notificationInterval percent granularity for progress webhooks (e.g. 25 = every 25%)
     */
    public BulkTransferEnvelope bulkTransfer(String batchReference,
                                             String title,
                                             String narration,
                                             String sourceAccountNumber,
                                             java.util.List<BulkItem> items,
                                             String onValidationFailure,
                                             int notificationInterval) {
        Map<String, Object> body = new HashMap<>();
        body.put("title", truncate(title, 100));
        body.put("batchReference", batchReference);
        body.put("narration", truncate(narration, 100));
        body.put("sourceAccountNumber", sourceAccountNumber);
        body.put("onValidationFailure",
                (onValidationFailure == null || onValidationFailure.isBlank())
                        ? "CONTINUE" : onValidationFailure);
        body.put("notificationInterval", notificationInterval <= 0 ? 25 : notificationInterval);

        java.util.List<Map<String, Object>> tx = new java.util.ArrayList<>(items.size());
        for (BulkItem it : items) {
            Map<String, Object> row = new HashMap<>();
            row.put("amount", it.amount().setScale(2, RoundingMode.HALF_UP));
            row.put("reference", it.reference());
            row.put("narration", truncate(it.narration(), 100));
            row.put("destinationBankCode", it.destinationBankCode());
            row.put("destinationAccountNumber", it.destinationAccountNumber());
            row.put("currency", "NGN");
            tx.add(row);
        }
        body.put("transactionList", tx);

        log.info("Bulk Transfer request batchReference={} items={} sourceAcct={}",
                batchReference, items.size(), sourceAccountNumber);
        return api.post(PATH_BULK_TRANSFER, body, BulkTransferEnvelope.class);
    }

    /** Aggregate summary for a bulk batch — status + totals. */
    public BulkTransferEnvelope bulkSummary(String batchReference) {
        String uri = PATH_BULK_SUMMARY + "?reference=" + batchReference;
        log.info("Bulk Transfer summary batchReference={}", batchReference);
        return api.get(uri, BulkTransferEnvelope.class);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    // -------------------------------------------------------------------------
    // Response envelopes
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SingleTransferEnvelope(boolean requestSuccessful,
                                         String responseMessage,
                                         String responseCode,
                                         SingleTransferBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record SingleTransferBody(String reference,
                                         String transactionReference,
                                         String status,
                                         BigDecimal amount,
                                         String destinationAccountName) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaycodeEnvelope(boolean requestSuccessful,
                                  String responseMessage,
                                  String responseCode,
                                  PaycodeBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record PaycodeBody(String reference,
                                  String paycode,
                                  BigDecimal amount,
                                  String status,
                                  String beneficiary) {
        }
    }

    /**
     * One row of a bulk transfer. Kept as a record here so the service
     * layer can build the list without touching the JSON key names.
     */
    public record BulkItem(BigDecimal amount,
                           String reference,
                           String narration,
                           String destinationBankCode,
                           String destinationAccountNumber) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BulkTransferEnvelope(boolean requestSuccessful,
                                       String responseMessage,
                                       String responseCode,
                                       BulkTransferBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record BulkTransferBody(String batchReference,
                                       BigDecimal totalAmount,
                                       BigDecimal totalFee,
                                       /** PENDING / IN_PROGRESS / COMPLETED / FAILED / PENDING_AUTHORIZATION */
                                       String batchStatus,
                                       String dateCreated,
                                       Integer totalTxns,
                                       Integer successfulTxns,
                                       Integer failedTxns) {
        }
    }
}
