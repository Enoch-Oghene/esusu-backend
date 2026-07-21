package com.esusu.backend.webhook.handler;

import com.esusu.backend.loan.Loan;
import com.esusu.backend.loan.LoanRepository;
import com.esusu.backend.loan.LoanStatus;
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
 * Handles Monnify's {@code FAILED_DISBURSEMENT} webhook — the negative
 * counterpart to {@code SUCCESSFUL_DISBURSEMENT} (§10, §6).
 *
 * <p>Routes to {@link PayoutService#markFailed} for group cycle payouts
 * or to a loan-status flip for loan disbursements. The loan branch
 * intentionally does NOT reverse wallet balances — the group wallet
 * was never actually debited (the diagnostic path does that, but the
 * real path leaves the loan APPROVED until this webhook arrives). So
 * a failed loan disbursement is a status revert to APPROVED with a
 * failure reason stashed for admin review.
 *
 * <p>Payouts are trickier — {@code PayoutService.execute} sets state to
 * PROCESSING but doesn't move balances. Only {@code markCompleted}
 * does, on the success path. So a FAILED_DISBURSEMENT arriving against
 * a PROCESSING payout is a pure status flip too. If the payout is
 * somehow already COMPLETED and we get a FAILED webhook, that's a
 * real inconsistency and we log-fail loudly rather than reversing
 * (reversal is what {@code REVERSED_TRANSACTION} exists for).
 *
 * <p>Failure code / reason capture matters here — Monnify's D06 (IP not
 * whitelisted) code needs to be surfaced to ops promptly, spec §6.
 * Phase 9 records it on the row; the alerting hook is Phase 11.
 */
@Component
@Profile("!test")
public class FailedDisbursementHandler implements WebhookEventHandler {

    private static final Logger log = LoggerFactory.getLogger(FailedDisbursementHandler.class);

    private static final String PAYOUT_REF_PREFIX = "esusu-payout-";
    private static final String LOAN_REF_PREFIX = "esusu-loan-";

    private final PayoutRepository payouts;
    private final PayoutService payoutService;
    private final LoanRepository loans;

    public FailedDisbursementHandler(PayoutRepository payouts,
                                     PayoutService payoutService,
                                     LoanRepository loans) {
        this.payouts = payouts;
        this.payoutService = payoutService;
        this.loans = loans;
    }

    @Override
    public String eventType() {
        return "FAILED_DISBURSEMENT";
    }

    @Override
    public void handle(WebhookEvent event, JsonNode eventData) {
        String ref = firstNonNull(
                textOrNull(eventData, "reference"),
                textOrNull(eventData, "paymentReference"),
                textOrNull(eventData, "transactionReference"));
        if (ref == null) {
            throw new IllegalStateException(
                    "FAILED_DISBURSEMENT payload had no reference field to route on");
        }

        String failureCode = textOrNull(eventData, "responseCode");
        String failureReason = firstNonNull(
                textOrNull(eventData, "responseMessage"),
                textOrNull(eventData, "failureReason"),
                "Disbursement failed (no reason provided by Monnify)");

        if (ref.startsWith(PAYOUT_REF_PREFIX)) {
            handlePayoutFailure(event, ref, failureCode, failureReason);
        } else if (ref.startsWith(LOAN_REF_PREFIX)) {
            handleLoanFailure(event, ref, failureCode, failureReason);
        } else {
            throw new IllegalStateException(
                    "Failed-disbursement reference has unknown prefix: " + ref);
        }
    }

    private void handlePayoutFailure(WebhookEvent event, String ref,
                                     String failureCode, String failureReason) {
        Payout p = payouts.findByMonnifyTransferReference(ref)
                .or(() -> parseUuidAfterPrefix(ref, PAYOUT_REF_PREFIX).flatMap(payouts::findById))
                .orElseThrow(() -> new IllegalStateException(
                        "No payout matches reference " + ref));

        if (p.getStatus() == PayoutStatus.FAILED) {
            log.info("Payout {} already FAILED for webhook {} - no-op", p.getId(), event.getId());
            return;
        }
        if (p.getStatus() == PayoutStatus.COMPLETED) {
            // Inconsistency: Monnify says failed but we've already booked
            // the completion. Do NOT flip to FAILED — that would leave
            // wallet balances and status disagreeing. Alert instead.
            throw new IllegalStateException(
                    "Payout " + p.getId() + " is COMPLETED but Monnify reports FAILED (code="
                            + failureCode + "); manual reconciliation required");
        }

        payoutService.markFailed(p.getId(), failureCode, failureReason);
        log.info("Payout {} marked FAILED via webhook {} (code={}, reason={})",
                p.getId(), event.getId(), failureCode, failureReason);
    }

    private void handleLoanFailure(WebhookEvent event, String ref,
                                   String failureCode, String failureReason) {
        Loan loan = loans.findByMonnifyDisbursementReference(ref)
                .or(() -> parseUuidAfterPrefix(ref, LOAN_REF_PREFIX).flatMap(loans::findById))
                .orElseThrow(() -> new IllegalStateException(
                        "No loan matches reference " + ref));

        if (loan.getStatus() != LoanStatus.APPROVED) {
            // Either already back at APPROVED (idempotent) or gone past
            // APPROVED (real inconsistency).
            if (loan.getStatus() == LoanStatus.APPROVED) {
                log.info("Loan {} already back at APPROVED for webhook {} - no-op",
                        loan.getId(), event.getId());
                return;
            }
            throw new IllegalStateException(
                    "Loan " + loan.getId() + " in unexpected status " + loan.getStatus()
                            + " for FAILED_DISBURSEMENT (code=" + failureCode + ")");
        }

        // Loan disbursement failed BEFORE any balances moved. Simplest
        // recovery is to clear the reference so a retry can allocate a
        // new one, and record the failure for admin review. Fuller
        // failure-state modelling (a DISBURSEMENT_FAILED loan status) is
        // Phase 10+ territory.
        loan.setMonnifyDisbursementReference(null);
        loans.save(loan);
        log.warn("Loan {} disbursement failed via webhook {} (code={}, reason={}); reset to APPROVED",
                loan.getId(), event.getId(), failureCode, failureReason);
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
