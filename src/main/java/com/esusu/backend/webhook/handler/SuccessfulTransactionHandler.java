package com.esusu.backend.webhook.handler;

import com.esusu.backend.contribution.Contribution;
import com.esusu.backend.contribution.ContributionRepository;
import com.esusu.backend.contribution.ContributionService;
import com.esusu.backend.contribution.ContributionStatus;
import com.esusu.backend.observability.EsusuMetrics;
import com.esusu.backend.webhook.WebhookEvent;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Handles Monnify's {@code SUCCESSFUL_TRANSACTION} webhook — fired when
 * a hosted-checkout payment completes OR when a bank transfer to a
 * reserved account lands (§10).
 *
 * <p>Contribution lookup uses two parallel strategies, tried in order:
 * <ol>
 *   <li><b>Direct:</b> query by {@code monnify_transaction_reference}.
 *       This works for CHECKOUT contributions where {@code ContributionService.create}
 *       already stored the reference returned by Monnify's Init Transaction call.</li>
 *   <li><b>Prefix parse:</b> if {@code paymentReference} starts with our
 *       {@code esusu-contrib-} prefix, extract the trailing UUID and look
 *       up by primary key. This is the RESERVED_ACCOUNT path — that
 *       contribution has no {@code monnify_transaction_reference} until
 *       the webhook lands.</li>
 * </ol>
 *
 * <p>The heavy lifting (wallet credit, ledger row, trust event,
 * notification) lives in {@link ContributionService#markPaid} — the
 * same code path the sandbox diagnostic uses. This handler exists only
 * to bridge Monnify's reference conventions into that method.
 *
 * <p>Idempotency: {@code markPaid} short-circuits on already-PAID rows,
 * and the webhook dispatcher itself has already deduplicated at the
 * (type, ref) level. Two layers of safety here are deliberate — money
 * movements deserve them.
 */
@Component
@Profile("!test")
public class SuccessfulTransactionHandler implements WebhookEventHandler {

    private static final Logger log = LoggerFactory.getLogger(SuccessfulTransactionHandler.class);

    /** Matches the prefix set in {@code ContributionService.PAYMENT_REF_PREFIX}. */
    private static final String CONTRIB_REF_PREFIX = "esusu-contrib-";

    private final ContributionRepository contributions;
    private final ContributionService contributionService;
    private final EsusuMetrics metrics;
    /**
     * Optional — {@code null} in the {@code test} profile where the
     * offline-payin package's service isn't wired. Non-null in every
     * runtime profile.
     */
    private final com.esusu.backend.offlinepayin.OfflinePayinService offlinePayinService;

    public SuccessfulTransactionHandler(ContributionRepository contributions,
                                        ContributionService contributionService,
                                        EsusuMetrics metrics,
                                        @org.springframework.beans.factory.annotation.Autowired(required = false)
                                        com.esusu.backend.offlinepayin.OfflinePayinService offlinePayinService) {
        this.contributions = contributions;
        this.contributionService = contributionService;
        this.metrics = metrics;
        this.offlinePayinService = offlinePayinService;
    }

    @Override
    public String eventType() {
        return "SUCCESSFUL_TRANSACTION";
    }

    @Override
    public void handle(WebhookEvent event, JsonNode eventData) {
        // Phase 13 metric: contribution.processed{outcome=success|failure}
        // wraps the whole handler body. Emitted here (not in
        // ContributionService.markPaid) because MONITORING.md defines this
        // metric as an INGESTION signal — drift vs webhook.received reveals
        // ingestion-side bugs. The idempotent no-op path also counts as
        // success (the webhook was processed as intended: recognised as
        // already-applied, no action needed).
        try {
            handleInternal(event, eventData);
            metrics.contributionProcessed("success");
        } catch (RuntimeException e) {
            metrics.contributionProcessed("failure");
            throw e;
        }
    }

    private void handleInternal(WebhookEvent event, JsonNode eventData) {
        String paymentReference = textOrNull(eventData, "paymentReference");
        String transactionReference = textOrNull(eventData, "transactionReference");

        // OFFLINE_PAYMENT_AGENT branch (P8). When a Moniepoint agent
        // finishes collecting cash from a payer we vetted via the
        // Payer Verification callback, Monnify sends a
        // SUCCESSFUL_TRANSACTION event with product.type ==
        // "OFFLINE_PAYMENT_AGENT" and paymentMethod == "CASH". We look
        // up the token by (productCode, paymentRecipientId) — which
        // come from the event's product block (Monnify puts the
        // product code in product.reference for offline products) —
        // and flip it CONSUMED. Downstream group wallet credit for
        // offline payments is a next-session enhancement.
        JsonNode product = eventData.get("product");
        if (product != null && product.hasNonNull("type")
                && "OFFLINE_PAYMENT_AGENT".equalsIgnoreCase(product.get("type").asText())
                && offlinePayinService != null) {
            String productCode = product.hasNonNull("reference") ? product.get("reference").asText() : null;
            // The recipient id is echoed on offlineProductInformation on
            // real payloads; some sandbox variants put it under
            // paymentSourceInformation. Try both.
            String recipientId = null;
            JsonNode offlineInfo = eventData.get("offlineProductInformation");
            if (offlineInfo != null && offlineInfo.hasNonNull("paymentRecipientId")) {
                recipientId = offlineInfo.get("paymentRecipientId").asText();
            }
            if (recipientId == null) {
                JsonNode source = eventData.get("paymentSourceInformation");
                if (source != null && source.hasNonNull("paymentRecipientId")) {
                    recipientId = source.get("paymentRecipientId").asText();
                }
            }
            if (productCode != null && recipientId != null) {
                var consumed = offlinePayinService.markConsumedByAgent(
                        productCode, recipientId, transactionReference);
                if (consumed.isPresent()) {
                    log.info("Offline agent payment consumed token {} for txn {}",
                            consumed.get().getId(), transactionReference);
                } else {
                    log.warn("Offline agent payment for unknown token productCode={} recipient={} txn={}",
                            productCode, recipientId, transactionReference);
                }
            } else {
                log.warn("OFFLINE_PAYMENT_AGENT event missing productCode/recipientId; txn={}",
                        transactionReference);
            }
            // Don't fall through to the contribution lookup — offline
            // payments don't have a pre-existing Contribution row.
            return;
        }

        // Prefer paymentReference — that's OUR reference, we know its shape.
        // Fall back to transactionReference — Monnify's own id, useful for
        // rows that were created via Checkout since we stored that value.
        Optional<Contribution> found = Optional.empty();
        if (paymentReference != null) {
            found = contributions.findByMonnifyTransactionReference(paymentReference)
                    .or(() -> lookupByPrefix(paymentReference));
        }
        if (found.isEmpty() && transactionReference != null) {
            found = contributions.findByMonnifyTransactionReference(transactionReference);
        }

        if (found.isEmpty()) {
            throw new IllegalStateException(
                    "No contribution matches paymentReference=" + paymentReference
                    + " or transactionReference=" + transactionReference);
        }

        Contribution c = found.get();
        if (c.getStatus() == ContributionStatus.PAID || c.getStatus() == ContributionStatus.LATE) {
            // Idempotent — Monnify sometimes delivers the same webhook twice
            // across the initial delivery and a retry window even without
            // hitting the (type, ref) uniqueness (e.g. the first delivery's
            // signature was wrong but the second's was correct). Bail out
            // cleanly with a log line and no exception.
            log.info("Contribution {} already {} for webhook {} - no-op",
                    c.getId(), c.getStatus(), event.getId());
            return;
        }

        // Attach Monnify's reference to the row so subsequent lookups are
        // direct. For RESERVED_ACCOUNT this is where the reference first
        // gets recorded — before markPaid so the ledger entry it writes
        // carries the reference too (the LedgerService uses it as an
        // idempotency anchor via the unique partial index).
        if (c.getMonnifyTransactionReference() == null && transactionReference != null) {
            c.setMonnifyTransactionReference(transactionReference);
            contributions.save(c);
        }

        contributionService.markPaid(c.getId());
        log.info("Contribution {} marked PAID via webhook {} (paymentRef={}, txRef={})",
                c.getId(), event.getId(), paymentReference, transactionReference);
    }

    private Optional<Contribution> lookupByPrefix(String paymentReference) {
        if (paymentReference == null || !paymentReference.startsWith(CONTRIB_REF_PREFIX)) {
            return Optional.empty();
        }
        String uuidPart = paymentReference.substring(CONTRIB_REF_PREFIX.length());
        try {
            UUID id = UUID.fromString(uuidPart);
            return contributions.findById(id);
        } catch (IllegalArgumentException e) {
            // Not a UUID — someone's spoofing the prefix, or the ref got mangled.
            return Optional.empty();
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null) return null;
        JsonNode child = node.get(field);
        return (child == null || child.isNull()) ? null : child.asText();
    }
}
