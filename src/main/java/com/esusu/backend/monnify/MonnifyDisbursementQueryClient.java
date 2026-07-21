package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Thin wrapper over Monnify's <b>Single Disbursement Summary</b>
 * endpoint — {@code GET /api/v2/disbursements/single/summary?reference={ref}}.
 * Used by the Phase 10 reconciliation job to look up a payout's or a
 * loan disbursement's upstream state (both share the disbursement rail).
 *
 * <p>Same 404 / envelope-failure translation as
 * {@link MonnifyTransactionQueryClient} — missing upstream is an
 * {@link Optional#empty()}, upstream errors propagate as
 * {@link MonnifyApiException}.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyDisbursementQueryClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyDisbursementQueryClient.class);

    /** Monnify Single Disbursement Summary endpoint (Disbursements — as of Jan 2026 docs). */
    private static final String PATH_SUMMARY = "/api/v2/disbursements/single/summary";

    private final MonnifyApiClient api;

    public MonnifyDisbursementQueryClient(MonnifyApiClient api) {
        this.api = api;
    }

    /**
     * Looks up the disbursement whose {@code reference} matches the
     * argument. Returns empty on 404 / not-found envelope, present with
     * the parsed body otherwise.
     */
    public Optional<DisbursementSummary> queryByReference(String reference) {
        if (reference == null || reference.isBlank()) return Optional.empty();
        String encoded = URLEncoder.encode(reference, StandardCharsets.UTF_8);
        String uri = PATH_SUMMARY + "?reference=" + encoded;
        try {
            SummaryEnvelope env = api.get(uri, SummaryEnvelope.class);
            if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
                return Optional.empty();
            }
            return Optional.of(env.responseBody());
        } catch (MonnifyApiException e) {
            if (e.getStatus() == 404) {
                log.debug("Monnify has no disbursement for reference={} (404)", reference);
                return Optional.empty();
            }
            throw e;
        }
    }

    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SummaryEnvelope(boolean requestSuccessful,
                                   String responseMessage,
                                   String responseCode,
                                   DisbursementSummary responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DisbursementSummary(String reference,
                                      String status,
                                      BigDecimal amount,
                                      String narration,
                                      String dateCreated) {
    }
}
