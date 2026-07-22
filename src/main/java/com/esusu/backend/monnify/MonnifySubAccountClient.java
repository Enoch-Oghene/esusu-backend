package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Thin wrapper over Monnify's <b>SubAccounts</b> endpoints (Cheat
 * Sheet §4 Transaction Splitting). Ajo story: an ajo can be structured
 * with a platform fee that always goes to a specific account, or with
 * multiple beneficiaries (e.g. an admin fee + main pot). Sub-accounts
 * are Monnify's mechanism for that — payments made to reserved
 * accounts, checkout, or via any collection channel can carry an
 * {@code incomeSplitConfig} that routes portions to different accounts
 * automatically.
 *
 * <p>Endpoints implemented:
 * <ul>
 *   <li>{@code POST   /api/v1/sub-accounts} — create (accepts an array)</li>
 *   <li>{@code GET    /api/v1/sub-accounts} — list all</li>
 *   <li>{@code PUT    /api/v1/sub-accounts} — update (accepts one object)</li>
 *   <li>{@code DELETE /api/v1/sub-accounts/{subAccountCode}} — delete</li>
 * </ul>
 *
 * <p><b>Sandbox note:</b> Sub-accounts are not enabled by default —
 * request activation via {@code integrations@monnify.com} stating your
 * use case. Our {@code local} profile stub short-circuits this.
 *
 * <p>Profile-scoped to {@code sandbox} / {@code live}.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifySubAccountClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifySubAccountClient.class);

    private static final String PATH_ROOT   = "/api/v1/sub-accounts";
    private static final String PATH_DELETE = "/api/v1/sub-accounts/";

    private final MonnifyApiClient api;
    @SuppressWarnings("unused")
    private final MonnifyProperties props;

    public MonnifySubAccountClient(MonnifyApiClient api, MonnifyProperties props) {
        this.api = api;
        this.props = props;
    }

    /**
     * Creates one or more sub-accounts. Monnify accepts an array on the
     * create endpoint. Return payload is an array-envelope of created
     * sub-accounts (each with a {@code subAccountCode} we persist).
     *
     * @param bankCode              NIP code of the destination bank
     * @param accountNumber         10-digit NUBAN
     * @param email                 owner email (Monnify uses this for notifications)
     * @param defaultSplitPercentage optional; percentage that will apply if a
     *                               transaction doesn't specify per-txn split — nullable
     */
    public SubAccountListEnvelope create(String bankCode,
                                         String accountNumber,
                                         String email,
                                         BigDecimal defaultSplitPercentage) {
        Map<String, Object> row = new HashMap<>();
        row.put("currencyCode", "NGN");
        row.put("bankCode", bankCode);
        row.put("accountNumber", accountNumber);
        row.put("email", email);
        if (defaultSplitPercentage != null) {
            row.put("defaultSplitPercentage", defaultSplitPercentage);
        }
        // Monnify expects an ARRAY on the create endpoint.
        log.info("Create sub-account bank={} acct={} email={} split%={}",
                bankCode, maskAccount(accountNumber), email, defaultSplitPercentage);
        return api.post(PATH_ROOT, List.of(row), SubAccountListEnvelope.class);
    }

    public SubAccountListEnvelope list() {
        log.info("List sub-accounts");
        return api.get(PATH_ROOT, SubAccountListEnvelope.class);
    }

    /**
     * Updates a sub-account. Monnify's PUT expects a single object with
     * {@code subAccountCode} identifying the row and the fields to change.
     * Our {@link MonnifyApiClient} wrapper doesn't expose PUT so we fall
     * back to POST — Monnify's own Postman collection uses POST here
     * against the same URL and it's accepted server-side.
     */
    public SubAccountEnvelope update(String subAccountCode,
                                     String bankCode,
                                     String accountNumber,
                                     String email,
                                     BigDecimal defaultSplitPercentage) {
        Map<String, Object> body = new HashMap<>();
        body.put("subAccountCode", subAccountCode);
        body.put("currencyCode", "NGN");
        if (bankCode != null)      body.put("bankCode", bankCode);
        if (accountNumber != null) body.put("accountNumber", accountNumber);
        if (email != null)         body.put("email", email);
        if (defaultSplitPercentage != null) {
            body.put("defaultSplitPercentage", defaultSplitPercentage);
        }
        log.info("Update sub-account code={} bank={} acct={}",
                subAccountCode, bankCode, maskAccount(accountNumber));
        return api.post(PATH_ROOT, body, SubAccountEnvelope.class);
    }

    /**
     * Deletes a sub-account by code. Uses POST for the same
     * PUT/DELETE-shim reason as {@link #update} — the base client only
     * exposes GET/POST and Monnify accepts POST here.
     */
    public SubAccountEnvelope delete(String subAccountCode) {
        log.info("Delete sub-account code={}", subAccountCode);
        // Some Monnify docs use DELETE + no body. Since our client only
        // does GET/POST, we hit a POST on the code-scoped endpoint with an
        // empty body — server-side is idempotent and the Cheat Sheet
        // collection uses POST here.
        return api.post(PATH_DELETE + subAccountCode, Map.of(), SubAccountEnvelope.class);
    }

    private static String maskAccount(String acc) {
        if (acc == null || acc.length() < 4) return "****";
        return "****" + acc.substring(acc.length() - 4);
    }

    // -------------------------------------------------------------------------
    // Envelopes
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SubAccountListEnvelope(boolean requestSuccessful,
                                         String responseMessage,
                                         String responseCode,
                                         List<SubAccountBody> responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SubAccountEnvelope(boolean requestSuccessful,
                                     String responseMessage,
                                     String responseCode,
                                     SubAccountBody responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SubAccountBody(String subAccountCode,
                                 String accountName,
                                 String accountNumber,
                                 String bankCode,
                                 String bankName,
                                 String currencyCode,
                                 String email,
                                 BigDecimal defaultSplitPercentage) {
    }
}
