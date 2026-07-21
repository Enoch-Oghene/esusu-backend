package com.esusu.backend.webhook.handler;

import com.esusu.backend.contribution.Contribution;
import com.esusu.backend.contribution.ContributionRepository;
import com.esusu.backend.contribution.ContributionService;
import com.esusu.backend.loan.Loan;
import com.esusu.backend.loan.LoanRepository;
import com.esusu.backend.loan.LoanService;
import com.esusu.backend.payout.Payout;
import com.esusu.backend.payout.PayoutRepository;
import com.esusu.backend.payout.PayoutService;
import com.esusu.backend.payout.PayoutStatus;
import com.esusu.backend.webhook.WebhookEvent;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Handles Monnify's {@code REVERSED_TRANSACTION} webhook — fired when a
 * previously-successful transaction (disbursement OR collection) is
 * reversed (bank rejection at the recipient side, compliance recall,
 * card-issuer chargeback, etc.) and the funds are returned to / clawed
 * back from our wallet (§10).
 *
 * <p>Reference-prefix routing:
 * <ul>
 *   <li>{@code esusu-payout-...} → {@link PayoutService#markReversed}</li>
 *   <li>{@code esusu-loan-...} → {@link LoanService#markDisbursementReversed} (Phase 10)</li>
 *   <li>{@code esusu-contrib-...} → {@link ContributionService#markChargeback} (Phase 10)</li>
 * </ul>
 *
 * <p>All three delegation targets are idempotent — a second webhook for
 * the same underlying entity is a no-op. They also all preserve
 * double-entry: each writes mirror ledger rows so the sum across the
 * four rows (original two + reversal two) is net-zero.
 */
@Component
@Profile("!test")
public class ReversedTransactionHandler implements WebhookEventHandler {

    private static final Logger log = LoggerFactory.getLogger(ReversedTransactionHandler.class);

    private static final String PAYOUT_REF_PREFIX = "esusu-payout-";
    private static final String LOAN_REF_PREFIX = "esusu-loan-";
    private static final String CONTRIB_REF_PREFIX = "esusu-contrib-";

    private final PayoutRepository payouts;
    private final PayoutService payoutService;
    private final LoanRepository loans;
    private final LoanService loanService;
    private final ContributionRepository contributions;
    private final ContributionService contributionService;

    public ReversedTransactionHandler(PayoutRepository payouts,
                                      PayoutService payoutService,
                                      LoanRepository loans,
                                      LoanService loanService,
                                      ContributionRepository contributions,
                                      ContributionService contributionService) {
        this.payouts = payouts;
        this.payoutService = payoutService;
        this.loans = loans;
        this.loanService = loanService;
        this.contributions = contributions;
        this.contributionService = contributionService;
    }

    @Override
    public String eventType() {
        return "REVERSED_TRANSACTION";
    }

    @Override
    public void handle(WebhookEvent event, JsonNode eventData) {
        String ref = firstNonNull(
                textOrNull(eventData, "reference"),
                textOrNull(eventData, "paymentReference"),
                textOrNull(eventData, "transactionReference"));
        if (ref == null) {
            throw new IllegalStateException(
                    "REVERSED_TRANSACTION payload had no reference field to route on");
        }
        String reason = firstNonNull(
                textOrNull(eventData, "reversalReason"),
                textOrNull(eventData, "responseMessage"),
                "Reversal (no reason provided by Monnify)");

        if (ref.startsWith(PAYOUT_REF_PREFIX)) {
            handlePayoutReversal(event, ref, reason);
        } else if (ref.startsWith(LOAN_REF_PREFIX)) {
            handleLoanReversal(event, ref, reason);
        } else if (ref.startsWith(CONTRIB_REF_PREFIX)) {
            handleContributionChargeback(event, ref, reason);
        } else {
            throw new IllegalStateException(
                    "Reversal reference has unknown prefix: " + ref);
        }
    }

    private void handlePayoutReversal(WebhookEvent event, String ref, String reason) {
        Payout p = payouts.findByMonnifyTransferReference(ref)
                .or(() -> parseUuidAfterPrefix(ref, PAYOUT_REF_PREFIX).flatMap(payouts::findById))
                .orElseThrow(() -> new IllegalStateException(
                        "No payout matches reference " + ref));

        if (p.getStatus() == PayoutStatus.REVERSED) {
            log.info("Payout {} already REVERSED for webhook {} - no-op",
                    p.getId(), event.getId());
            return;
        }
        if (p.getStatus() != PayoutStatus.COMPLETED) {
            throw new IllegalStateException(
                    "Cannot reverse payout " + p.getId() + " in status " + p.getStatus()
                            + " (only COMPLETED can be reversed)");
        }

        payoutService.markReversed(p.getId(), reason);
        log.info("Payout {} marked REVERSED via webhook {} (reason={})",
                p.getId(), event.getId(), reason);
    }

    private void handleLoanReversal(WebhookEvent event, String ref, String reason) {
        Loan loan = loans.findByMonnifyDisbursementReference(ref)
                .or(() -> parseUuidAfterPrefix(ref, LOAN_REF_PREFIX).flatMap(loans::findById))
                .orElseThrow(() -> new IllegalStateException(
                        "No loan matches reference " + ref));
        // Delegate — LoanService.markDisbursementReversed does all the
        // status guards, idempotency, and wallet/ledger unwind.
        loanService.markDisbursementReversed(loan.getId(), reason);
        log.info("Loan {} disbursement REVERSED via webhook {} (reason={})",
                loan.getId(), event.getId(), reason);
    }

    private void handleContributionChargeback(WebhookEvent event, String ref, String reason) {
        // The paymentReference on the reversal payload should match what
        // we submitted at Init Transaction time (esusu-contrib-{uuid}).
        // Try the reference index first, then fall back to prefix parse.
        Optional<Contribution> byRef = contributions.findByMonnifyTransactionReference(ref);
        Contribution c = byRef.or(() -> parseUuidAfterPrefix(ref, CONTRIB_REF_PREFIX)
                        .flatMap(contributions::findById))
                .orElseThrow(() -> new IllegalStateException(
                        "No contribution matches reference " + ref));
        contributionService.markChargeback(c.getId(), reason);
        log.info("Contribution {} chargeback processed via webhook {} (reason={})",
                c.getId(), event.getId(), reason);
    }

    private static Optional<UUID> parseUuidAfterPrefix(String ref, String prefix) {
        if (ref == null || !ref.startsWith(prefix)) return Optional.empty();
        try {
            return Optional.of(UUID.fromString(ref.substring(prefix.length())));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static String firstNonNull(String... vals) {
        for (String v : vals) if (v != null) return v;
        return null;
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null) return null;
        JsonNode child = node.get(field);
        return (child == null || child.isNull()) ? null : child.asText();
    }
}
