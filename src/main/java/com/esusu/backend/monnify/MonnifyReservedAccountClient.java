package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Thin wrapper over Monnify's <b>Reserve Account (V2)</b> endpoint, which
 * provisions a persistent virtual bank account tied to an
 * {@code accountReference} we supply.
 *
 * <p>Once created, the customer can transfer to that account from any
 * Nigerian bank; Monnify credits it internally and fires a webhook
 * naming the {@code accountReference}. Reserved accounts are the
 * dominant collection channel in real-world Nigerian fintech because
 * users prefer bank-to-bank transfers over card entry.
 *
 * <p>We pass {@code getAllAvailableBanks = true} so Monnify provisions
 * a Moniepoint MFB account by default (Monnify's stated preference)
 * plus mirror accounts at every partner bank — the customer can transfer
 * to any of them.
 *
 * <p>Profile-scoped to sandbox / live.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyReservedAccountClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyReservedAccountClient.class);

    /** Monnify Reserve Account V2 endpoint. */
    private static final String PATH_RESERVE_ACCOUNT = "/api/v2/bank-transfer/reserved-accounts";

    private final MonnifyApiClient api;
    private final MonnifyProperties props;

    public MonnifyReservedAccountClient(MonnifyApiClient api, MonnifyProperties props) {
        this.api = api;
        this.props = props;
    }

    /**
     * Reserves a virtual bank account. Callers are responsible for
     * ensuring {@code accountReference} is unique per reservation and
     * for persisting the returned account details.
     *
     * @param accountReference our unique identifier (mapped from a group or user id)
     * @param accountName      shown on the payer's transfer confirmation
     * @param customerEmail    customer identity for compliance
     * @param customerName     customer identity for compliance
     */
    public ReserveAccountEnvelope reserve(String accountReference,
                                          String accountName,
                                          String customerEmail,
                                          String customerName) {
        Map<String, Object> body = new HashMap<>();
        body.put("accountReference", accountReference);
        body.put("accountName", accountName);
        body.put("currencyCode", "NGN");
        body.put("contractCode", props.contractCode());
        body.put("customerEmail", customerEmail);
        body.put("customerName", customerName);
        // Provision across every partner bank so the payer has options.
        body.put("getAllAvailableBanks", true);

        log.info("Reserve Account request accountReference={}", accountReference);
        return api.post(PATH_RESERVE_ACCOUNT, body, ReserveAccountEnvelope.class);
    }

    // -------------------------------------------------------------------------
    // Response envelope
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReserveAccountEnvelope(boolean requestSuccessful,
                                         String responseMessage,
                                         String responseCode,
                                         ReserveAccountBody responseBody) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record ReserveAccountBody(String contractCode,
                                         String accountReference,
                                         String accountName,
                                         String customerEmail,
                                         String customerName,
                                         String currencyCode,
                                         String status,
                                         String reservationReference,
                                         List<BankAccount> accounts) {
            @JsonIgnoreProperties(ignoreUnknown = true)
            public record BankAccount(String bankCode, String bankName, String accountNumber) {
            }
        }
    }
}
