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
 * Thin wrapper over Monnify's <b>Verify Transaction</b> endpoint —
 * {@code GET /api/v1/merchant/transactions/query?paymentReference={ref}}.
 * Used by the Phase 10 reconciliation job (spec §12) to look up a
 * contribution's upstream state one reference at a time.
 *
 * <p>Reconciliation uses per-reference lookups rather than the bulk
 * list endpoint because our sandbox / staging workloads are far below
 * the point where pagination cost matters, and per-reference lookups
 * scale gracefully to a subset of "just the ones we care about."
 * A bulk-list variant remains a viable Phase 11 optimization.
 *
 * <p>404s and envelope {@code requestSuccessful=false} responses are
 * translated to {@link Optional#empty()} — "Monnify has no record of
 * this reference." That's a legitimate reconciliation finding
 * ({@code UPSTREAM_MISSING}), not an error. Other failures (5xx,
 * network, malformed body) propagate as {@link MonnifyApiException}
 * and become {@code UPSTREAM_ERROR} findings.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyTransactionQueryClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyTransactionQueryClient.class);

    /** Monnify Verify Transaction endpoint (Merchant Payments — as of Jan 2026 docs). */
    private static final String PATH_QUERY = "/api/v1/merchant/transactions/query";

    private final MonnifyApiClient api;

    public MonnifyTransactionQueryClient(MonnifyApiClient api) {
        this.api = api;
    }

    /**
     * Looks up the transaction whose {@code paymentReference} matches
     * the argument. Returns empty on 404 / not-found envelope, present
     * with the parsed body otherwise.
     */
    public Optional<TransactionSummary> queryByPaymentReference(String paymentReference) {
        if (paymentReference == null || paymentReference.isBlank()) return Optional.empty();
        String encoded = URLEncoder.encode(paymentReference, StandardCharsets.UTF_8);
        String uri = PATH_QUERY + "?paymentReference=" + encoded;
        try {
            QueryEnvelope env = api.get(uri, QueryEnvelope.class);
            if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
                return Optional.empty();
            }
            return Optional.of(env.responseBody());
        } catch (MonnifyApiException e) {
            if (e.getStatus() == 404) {
                log.debug("Monnify has no transaction for paymentReference={} (404)", paymentReference);
                return Optional.empty();
            }
            throw e;  // surfaces as UPSTREAM_ERROR to the caller
        }
    }

    // -------------------------------------------------------------------------
    // Response envelope + summary
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record QueryEnvelope(boolean requestSuccessful,
                                 String responseMessage,
                                 String responseCode,
                                 TransactionSummary responseBody) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TransactionSummary(String transactionReference,
                                     String paymentReference,
                                     String paymentStatus,
                                     BigDecimal amountPaid,
                                     BigDecimal totalPayable,
                                     String paidOn) {
    }
}
