package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Thin wrapper over Monnify's <b>Refund</b> endpoints (Cheat Sheet §7
 * Refunds). Ajo story: group admin refunds a contribution that was
 * paid via Monnify — funds flow back to the payer's originating
 * account (or an admin-specified destination) and we debit the group
 * wallet.
 *
 * <p>Endpoints implemented:
 * <ul>
 *   <li>{@code POST /api/v1/refunds/initiate-refund}</li>
 *   <li>{@code GET  /api/v1/refunds/{refundReference}}</li>
 *   <li>{@code GET  /api/v1/refunds}</li>
 * </ul>
 *
 * <p>Profile-scoped to {@code sandbox} / {@code live}.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyRefundClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyRefundClient.class);

    private static final String PATH_INITIATE = "/api/v1/refunds/initiate-refund";
    private static final String PATH_STATUS   = "/api/v1/refunds/";  // + {refundReference}
    private static final String PATH_LIST     = "/api/v1/refunds";

    private final MonnifyApiClient api;
    @SuppressWarnings("unused")
    private final MonnifyProperties props;

    public MonnifyRefundClient(MonnifyApiClient api, MonnifyProperties props) {
        this.api = api;
        this.props = props;
    }

    /**
     * Initiates a refund.
     *
     * @param refundReference        our merchant-supplied idempotency key
     * @param transactionReference   the original Monnify collection txn ref
     * @param refundAmount           NGN, rescaled to 2 decimals
     * @param refundReason           max 64 chars per Monnify docs
     * @param customerNote           max 16 chars per Monnify docs
     * @param destinationAccountNumber optional — null means "refund to original payer"
     * @param destinationAccountBankCode optional
     */
    public RefundEnvelope initiate(String refundReference,
                                   String transactionReference,
                                   BigDecimal refundAmount,
                                   String refundReason,
                                   String customerNote,
                                   String destinationAccountNumber,
                                   String destinationAccountBankCode) {
        Map<String, Object> body = new HashMap<>();
        body.put("refundReference", refundReference);
        body.put("transactionReference", transactionReference);
        body.put("refundAmount", refundAmount.setScale(2, RoundingMode.HALF_UP));
        if (refundReason != null && !refundReason.isBlank()) {
            body.put("refundReason", truncate(refundReason, 64));
        }
        if (customerNote != null && !customerNote.isBlank()) {
            body.put("customerNote", truncate(customerNote, 16));
        }
        if (destinationAccountNumber != null && !destinationAccountNumber.isBlank()) {
            body.put("destinationAccountNumber", destinationAccountNumber);
        }
        if (destinationAccountBankCode != null && !destinationAccountBankCode.isBlank()) {
            body.put("destinationAccountBankCode", destinationAccountBankCode);
        }

        log.info("Initiate refund refundReference={} txnRef={} amount={}",
                refundReference, transactionReference, refundAmount);
        return api.post(PATH_INITIATE, body, RefundEnvelope.class);
    }

    /** Fetches current status of a previously-initiated refund. */
    public RefundEnvelope get(String refundReference) {
        log.info("Get refund status refundReference={}", refundReference);
        return api.get(PATH_STATUS + refundReference, RefundEnvelope.class);
    }

    /** Paged list of refunds on this merchant. */
    public RefundListEnvelope list(int pageSize, int pageNumber) {
        String uri = PATH_LIST + "?size=" + pageSize + "&page=" + pageNumber;
        return api.get(uri, RefundListEnvelope.class);
    }

    // -------------------------------------------------------------------------

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    // -------------------------------------------------------------------------
    // Envelopes
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RefundEnvelope(boolean requestSuccessful,
                                 String responseMessage,
                                 String responseCode,
                                 RefundBody responseBody) {
    }

    /** Monnify returns a Spring-style page envelope for the list endpoint. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RefundListEnvelope(boolean requestSuccessful,
                                     String responseMessage,
                                     String responseCode,
                                     RefundListBody responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RefundListBody(List<RefundBody> content,
                                 boolean last,
                                 int totalElements,
                                 int totalPages,
                                 int size,
                                 int number) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RefundBody(String refundReference,
                             String transactionReference,
                             String refundReason,
                             String customerNote,
                             BigDecimal refundAmount,
                             /** PENDING / IN_PROGRESS / COMPLETED / FAILED */
                             String refundStatus,
                             /** FULL_REFUND / PARTIAL_REFUND */
                             String refundType,
                             String comment,
                             /** Monnify sends "dd/MM/yyyy hh:mm:ss a" strings — keep as-is; service parses on demand. */
                             String createdOn,
                             String completedOn) {
    }
}
