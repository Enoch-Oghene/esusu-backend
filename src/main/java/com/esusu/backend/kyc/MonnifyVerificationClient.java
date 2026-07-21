package com.esusu.backend.kyc;

import com.esusu.backend.monnify.MonnifyApiClient;
import com.esusu.backend.monnify.MonnifyApiException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile({"sandbox", "live"})
public class MonnifyVerificationClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyVerificationClient.class);

    // ---- Monnify endpoint paths (as of Jan 2026 docs; edit if paths change) ----
    private static final String PATH_NAME_ENQUIRY = "/api/v1/disbursements/account/validate";
    private static final String PATH_BVN_ACCOUNT_MATCH = "/api/v1/vas/bvn-account-match";
    private static final String PATH_BVN_DETAILS_MATCH = "/api/v1/vas/bvn-details-match";
    private static final String PATH_NIN_VERIFY = "/api/v1/vas/nin-details";

    private final MonnifyApiClient api;

    public MonnifyVerificationClient(MonnifyApiClient api) {
        this.api = api;
    }

    /**
     * Name Enquiry — free lookup that resolves the account holder's name
     * for a given bank + account number. Called before saving any
     * {@code BankAccount} row.
     */
    public NameEnquiryEnvelope nameEnquiry(String accountNumber, String bankCode) {
        String uri = PATH_NAME_ENQUIRY
                + "?accountNumber=" + URLEncoder.encode(accountNumber, StandardCharsets.UTF_8)
                + "&bankCode=" + URLEncoder.encode(bankCode, StandardCharsets.UTF_8);
        return api.get(uri, NameEnquiryEnvelope.class);
    }

    /**
     * BVN + Account Name Match — the Tier 1 promotion check. Confirms
     * that the supplied BVN belongs to the person named on the given bank
     * account.
     */
    public BvnAccountMatchEnvelope bvnAccountMatch(String bvn, String accountNumber, String bankCode) {
        Map<String, Object> body = new HashMap<>();
        body.put("bvn", bvn);
        body.put("bankCode", bankCode);
        body.put("accountNumber", accountNumber);
        return api.post(PATH_BVN_ACCOUNT_MATCH, body, BvnAccountMatchEnvelope.class);
    }

    /**
     * BVN Details Match — Tier 2 promotion. Confirms the user's claimed
     * personal details match CBN's record for the given BVN.
     */
    public BvnDetailsMatchEnvelope bvnDetailsMatch(String bvn, String firstName, String lastName, String dob) {
        Map<String, Object> body = new HashMap<>();
        body.put("bvn", bvn);
        body.put("name", firstName + " " + lastName);
        if (dob != null && !dob.isBlank()) body.put("dateOfBirth", dob);
        return api.post(PATH_BVN_DETAILS_MATCH, body, BvnDetailsMatchEnvelope.class);
    }

    /**
     * NIN Verification — Tier 3 promotion. Billed ~₦60 per call by
     * Monnify; we log a cost marker at INFO for reconciliation.
     */
    public NinVerifyEnvelope ninVerify(String nin) {
        log.info("MONNIFY_COST nin_verify billable=true amount_ngn=60");
        Map<String, Object> body = new HashMap<>();
        body.put("nin", nin);
        try {
            return api.post(PATH_NIN_VERIFY, body, NinVerifyEnvelope.class);
        } catch (MonnifyApiException e) {
            // Preserve the cost log above — we DID incur the call.
            throw e;
        }
    }

    // -------------------------------------------------------------------------
    // Response envelopes. Monnify wraps every payload the same way; we mirror
    // it here so callers get a consistent shape. Fields marked nullable are
    // present on success but absent on failure, and vice versa.
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NameEnquiryEnvelope(boolean requestSuccessful, String responseMessage,
                                      String responseCode, NameEnquiryBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record NameEnquiryBody(String accountNumber, String accountName, String bankCode) {}
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BvnAccountMatchEnvelope(boolean requestSuccessful, String responseMessage,
                                          String responseCode, BvnAccountMatchBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record BvnAccountMatchBody(String bvn, String accountNumber, String accountName,
                                          String matchStatus) {}
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BvnDetailsMatchEnvelope(boolean requestSuccessful, String responseMessage,
                                          String responseCode, BvnDetailsBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record BvnDetailsBody(String bvn, String matchStatus) {}
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NinVerifyEnvelope(boolean requestSuccessful, String responseMessage,
                                    String responseCode, NinBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record NinBody(String nin, String firstName, String lastName, String dateOfBirth) {}
    }
}
