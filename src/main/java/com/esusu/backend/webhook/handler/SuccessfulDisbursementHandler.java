package com.esusu.backend.webhook.handler;

import com.esusu.backend.loan.Loan;
import com.esusu.backend.loan.LoanRepository;
import com.esusu.backend.loan.LoanService;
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
 * Handles Monnify's {@code SUCCESSFUL_DISBURSEMENT} webhook — the
 * confirmation that a transfer we submitted actually landed at the
 * recipient's bank (§10, §6).
 *
 * <p>The webhook doesn't tell us WHICH internal entity a disbursement
 * belongs to; that mapping lives in our reference prefix convention:
 * <ul>
 *   <li>{@code esusu-payout-<uuid>} — {@link Payout} (group cycle payout)</li>
 *   <li>{@code esusu-loan-<uuid>} — {@link Loan} (loan disbursement)</li>
 * </ul>
 *
 * <p>Once routed, delegation lands in the same
 * {@code markCompleted / markDisbursed} methods used by the sandbox
 * diagnostics — which means the wallet + ledger + notification writes
 * that follow are exactly the code path exercised by the Phase 6 / 7
 * smoke tests. Reference: the handoff's "existing services -- the
 * handlers call into them, not reimplementing business logic" note.
 */
@Component
@Profile("!test")
public class SuccessfulDisbursementHandler implements WebhookEventHandler {

    private static final Logger log = LoggerFactory.getLogger(SuccessfulDisbursementHandler.class);

    private static final String PAYOUT_REF_PREFIX = "esusu-payout-";
    private static final String LOAN_REF_PREFIX = "esusu-loan-";

    private final PayoutRepository payouts;
    private final PayoutService payoutService;
    private final LoanRepository loans;
    private final LoanService loanService;

    public SuccessfulDisbursementHandler(PayoutRepository payouts,
                                         PayoutService payoutService,
                                         LoanRepository loans,
                                         LoanService loanService) {
        this.payouts = payouts;
        this.payoutService = payoutService;
        this.loans = loans;
        this.loanService = loanService;
    }

    @Override
    public String eventType() {
        return "SUCCESSFUL_DISBURSEMENT";
    }

    @Override
    public void handle(WebhookEvent event, JsonNode eventData) {
        String ref = firstNonNull(
                textOrNull(eventData, "reference"),
                textOrNull(eventData, "paymentReference"),
                textOrNull(eventData, "transactionReference"));
        if (ref == null) {
            throw new IllegalStateException(
                    "SUCCESSFUL_DISBURSEMENT payload had no reference field to route on");
        }

        if (ref.startsWith(PAYOUT_REF_PREFIX)) {
            handlePayout(event, ref);
        } else if (ref.startsWith(LOAN_REF_PREFIX)) {
            handleLoan(event, ref);
        } else {
            throw new IllegalStateException(
                    "Disbursement reference has unknown prefix: " + ref);
        }
    }

    // ---- Payout branch -----------------------------------------------------

    private void handlePayout(WebhookEvent event, String ref) {
        Optional<Payout> byRef = payouts.findByMonnifyTransferReference(ref);
        Optional<Payout> byId = byRef.isPresent() ? byRef : lookupPayoutByPrefix(ref);
        Payout p = byId.orElseThrow(() -> new IllegalStateException(
                "No payout matches reference " + ref));

        if (p.getStatus() == PayoutStatus.COMPLETED) {
            log.info("Payout {} already COMPLETED for webhook {} - no-op", p.getId(), event.getId());
            return;
        }
        if (p.getStatus() == PayoutStatus.FAILED || p.getStatus() == PayoutStatus.REVERSED) {
            throw new IllegalStateException(
                    "Cannot mark payout " + p.getId() + " COMPLETED from status " + p.getStatus());
        }

        // Attach the reference before markCompleted so its ledger write
        // carries the anchor.
        if (p.getMonnifyTransferReference() == null) {
            p.setMonnifyTransferReference(ref);
            payouts.save(p);
        }

        payoutService.markCompleted(p.getId());
        log.info("Payout {} marked COMPLETED via webhook {} (ref={})", p.getId(), event.getId(), ref);
    }

    // ---- Loan branch -------------------------------------------------------

    private void handleLoan(WebhookEvent event, String ref) {
        Optional<Loan> byRef = loans.findByMonnifyDisbursementReference(ref);
        Optional<Loan> byId = byRef.isPresent() ? byRef : lookupLoanByPrefix(ref);
        Loan loan = byId.orElseThrow(() -> new IllegalStateException(
                "No loan matches reference " + ref));

        if (loan.getStatus() == LoanStatus.DISBURSED
                || loan.getStatus() == LoanStatus.REPAYING
                || loan.getStatus() == LoanStatus.REPAID) {
            log.info("Loan {} already {} for webhook {} - no-op",
                    loan.getId(), loan.getStatus(), event.getId());
            return;
        }
        if (loan.getStatus() != LoanStatus.APPROVED) {
            throw new IllegalStateException(
                    "Cannot mark loan " + loan.getId() + " DISBURSED from status " + loan.getStatus());
        }

        if (loan.getMonnifyDisbursementReference() == null) {
            loan.setMonnifyDisbursementReference(ref);
            loans.save(loan);
        }
        loanService.markDisbursed(loan.getId());
        log.info("Loan {} marked DISBURSED via webhook {} (ref={})",
                loan.getId(), event.getId(), ref);
    }

    // ---- Helpers -----------------------------------------------------------

    private Optional<Payout> lookupPayoutByPrefix(String ref) {
        return parseUuidAfterPrefix(ref, PAYOUT_REF_PREFIX).flatMap(payouts::findById);
    }

    private Optional<Loan> lookupLoanByPrefix(String ref) {
        return parseUuidAfterPrefix(ref, LOAN_REF_PREFIX).flatMap(loans::findById);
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
