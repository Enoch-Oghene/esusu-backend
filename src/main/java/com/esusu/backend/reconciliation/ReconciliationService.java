package com.esusu.backend.reconciliation;

import com.esusu.backend.contribution.Contribution;
import com.esusu.backend.contribution.ContributionRepository;
import com.esusu.backend.contribution.ContributionStatus;
import com.esusu.backend.loan.Loan;
import com.esusu.backend.loan.LoanRepository;
import com.esusu.backend.monnify.MonnifyDisbursementQueryClient;
import com.esusu.backend.monnify.MonnifyDisbursementQueryClient.DisbursementSummary;
import com.esusu.backend.monnify.MonnifyTransactionQueryClient;
import com.esusu.backend.monnify.MonnifyTransactionQueryClient.TransactionSummary;
import com.esusu.backend.payout.Payout;
import com.esusu.backend.payout.PayoutRepository;
import com.esusu.backend.payout.PayoutStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Runs the reconciliation job (spec §12): compare local contributions,
 * payouts, and loans against Monnify's upstream state and record any
 * discrepancies as {@link ReconciliationFinding} rows.
 *
 * <p><b>Design principle:</b> record, never auto-correct. Every finding
 * is a signal for a human operator. Auto-correction would be
 * self-fulfilling — if the reconciliation and the write path both
 * had the same bug, auto-correction would propagate it silently.
 *
 * <p><b>Comparison approach (Phase 10):</b> per-reference lookups. For
 * each local row with a non-null Monnify reference, hit Monnify's Verify
 * Transaction (contributions) or Single Disbursement Summary (payouts,
 * loans) endpoint. This scales cheaply at our workload and gracefully
 * skips rows that never touched Monnify. A bulk-list variant remains
 * viable for Phase 11 if volume grows.
 *
 * <p>All persistence goes through {@link ReconciliationTx} so
 * {@code @Transactional} advice engages across the proxy boundary —
 * self-invocation would silently bypass the annotations (Phase 8 bug #13).
 */
@Service
@Profile({"sandbox", "live"})
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    /** Amount comparison tolerance — mirrors the ledger row scale (4 decimals). */
    private static final BigDecimal AMOUNT_TOLERANCE = new BigDecimal("0.0001");

    /** Cap per entity type per run — enough for a 24h window at expected volume. */
    private static final int BATCH_SIZE = 500;

    private final ReconciliationTx tx;
    private final ContributionRepository contributions;
    private final PayoutRepository payouts;
    private final LoanRepository loans;
    private final MonnifyTransactionQueryClient txQueryClient;
    private final MonnifyDisbursementQueryClient disbQueryClient;

    public ReconciliationService(ReconciliationTx tx,
                                  ContributionRepository contributions,
                                  PayoutRepository payouts,
                                  LoanRepository loans,
                                  MonnifyTransactionQueryClient txQueryClient,
                                  MonnifyDisbursementQueryClient disbQueryClient) {
        this.tx = tx;
        this.contributions = contributions;
        this.payouts = payouts;
        this.loans = loans;
        this.txQueryClient = txQueryClient;
        this.disbQueryClient = disbQueryClient;
    }

    /**
     * Executes one reconciliation run over the given time window and
     * returns the persisted {@link ReconciliationRun} row.
     *
     * <p>Runs OUTSIDE a single big transaction — each finding write
     * commits in its own short tx (via {@link ReconciliationTx}) so a
     * fatal error partway through still preserves the findings already
     * discovered. The run row's counters are updated in a final tx at
     * the end.
     */
    public ReconciliationRun runReconciliation(Instant windowStart, Instant windowEnd) {
        if (windowStart == null || windowEnd == null || !windowStart.isBefore(windowEnd)) {
            throw new IllegalArgumentException(
                    "Invalid reconciliation window: start=" + windowStart + " end=" + windowEnd);
        }

        ReconciliationRun run = tx.createRun(windowStart, windowEnd);
        log.info("Reconciliation run {} started for window [{} .. {})",
                run.getId(), windowStart, windowEnd);

        int contributionsChecked = 0;
        int payoutsChecked = 0;
        int loansChecked = 0;
        int findingsCount = 0;
        String failureMessage = null;

        try {
            List<Contribution> cList = contributions.findForReconciliation(
                    windowStart, windowEnd, PageRequest.of(0, BATCH_SIZE));
            for (Contribution c : cList) {
                findingsCount += checkContribution(run, c);
                contributionsChecked++;
            }
            List<Payout> pList = payouts.findForReconciliation(
                    windowStart, windowEnd, PageRequest.of(0, BATCH_SIZE));
            for (Payout p : pList) {
                findingsCount += checkPayout(run, p);
                payoutsChecked++;
            }
            List<Loan> lList = loans.findForReconciliation(
                    windowStart, windowEnd, PageRequest.of(0, BATCH_SIZE));
            for (Loan l : lList) {
                findingsCount += checkLoan(run, l);
                loansChecked++;
            }
        } catch (RuntimeException e) {
            log.error("Reconciliation run {} aborted", run.getId(), e);
            failureMessage = truncate(e.getClass().getSimpleName() + ": " + e.getMessage(), 2048);
        }

        return tx.finalizeRun(run.getId(), contributionsChecked, payoutsChecked,
                loansChecked, findingsCount, failureMessage);
    }

    // ------------------------------------------------------------------------
    // Per-entity checks
    // ------------------------------------------------------------------------

    /** @return number of findings written for this contribution */
    private int checkContribution(ReconciliationRun run, Contribution c) {
        String ref = c.getMonnifyTransactionReference();
        Optional<TransactionSummary> upstream = safeQuery(
                () -> txQueryClient.queryByPaymentReference(ref),
                run, ReconciliationEntityType.CONTRIBUTION, c.getId(),
                localSnapshot(c), "paymentReference=" + ref);
        if (upstream == null) return 1;  // UPSTREAM_ERROR finding already written
        if (upstream.isEmpty()) {
            tx.writeFinding(run, ReconciliationEntityType.CONTRIBUTION, c.getId(),
                    ReconciliationFindingType.UPSTREAM_MISSING,
                    // A charged-back contribution WILL often appear "upstream
                    // missing" — downgrade so it doesn't dominate the queue.
                    c.getStatus() == ContributionStatus.REFUNDED
                            ? ReconciliationSeverity.INFO
                            : ReconciliationSeverity.WARN,
                    localSnapshot(c),
                    "No Monnify transaction found for paymentReference=" + ref);
            return 1;
        }
        TransactionSummary txn = upstream.get();
        int count = 0;
        if (statusMismatchContribution(c.getStatus(), txn.paymentStatus())) {
            tx.writeFinding(run, ReconciliationEntityType.CONTRIBUTION, c.getId(),
                    ReconciliationFindingType.STATUS_MISMATCH,
                    ReconciliationSeverity.WARN,
                    localSnapshot(c),
                    "Monnify paymentStatus=" + txn.paymentStatus());
            count++;
        }
        if (txn.amountPaid() != null && amountMismatch(c.getAmount(), txn.amountPaid())) {
            tx.writeFinding(run, ReconciliationEntityType.CONTRIBUTION, c.getId(),
                    ReconciliationFindingType.AMOUNT_MISMATCH,
                    ReconciliationSeverity.CRITICAL,
                    localSnapshot(c),
                    "Monnify amountPaid=" + txn.amountPaid());
            count++;
        }
        return count;
    }

    private int checkPayout(ReconciliationRun run, Payout p) {
        String ref = p.getMonnifyTransferReference();
        Optional<DisbursementSummary> upstream = safeQuery(
                () -> disbQueryClient.queryByReference(ref),
                run, ReconciliationEntityType.PAYOUT, p.getId(),
                localSnapshot(p), "reference=" + ref);
        if (upstream == null) return 1;
        if (upstream.isEmpty()) {
            tx.writeFinding(run, ReconciliationEntityType.PAYOUT, p.getId(),
                    ReconciliationFindingType.UPSTREAM_MISSING,
                    ReconciliationSeverity.WARN,
                    localSnapshot(p),
                    "No Monnify disbursement found for reference=" + ref);
            return 1;
        }
        DisbursementSummary d = upstream.get();
        int count = 0;
        if (statusMismatchPayout(p.getStatus(), d.status())) {
            tx.writeFinding(run, ReconciliationEntityType.PAYOUT, p.getId(),
                    ReconciliationFindingType.STATUS_MISMATCH,
                    ReconciliationSeverity.WARN,
                    localSnapshot(p),
                    "Monnify status=" + d.status());
            count++;
        }
        if (d.amount() != null && amountMismatch(p.getAmount(), d.amount())) {
            tx.writeFinding(run, ReconciliationEntityType.PAYOUT, p.getId(),
                    ReconciliationFindingType.AMOUNT_MISMATCH,
                    ReconciliationSeverity.CRITICAL,
                    localSnapshot(p),
                    "Monnify amount=" + d.amount());
            count++;
        }
        return count;
    }

    private int checkLoan(ReconciliationRun run, Loan l) {
        String ref = l.getMonnifyDisbursementReference();
        Optional<DisbursementSummary> upstream = safeQuery(
                () -> disbQueryClient.queryByReference(ref),
                run, ReconciliationEntityType.LOAN, l.getId(),
                localSnapshot(l), "reference=" + ref);
        if (upstream == null) return 1;
        if (upstream.isEmpty()) {
            tx.writeFinding(run, ReconciliationEntityType.LOAN, l.getId(),
                    ReconciliationFindingType.UPSTREAM_MISSING,
                    ReconciliationSeverity.WARN,
                    localSnapshot(l),
                    "No Monnify disbursement found for reference=" + ref);
            return 1;
        }
        DisbursementSummary d = upstream.get();
        int count = 0;
        if ("FAILED".equalsIgnoreCase(d.status())
                && (l.getStatus() != com.esusu.backend.loan.LoanStatus.CANCELLED
                    && l.getStatus() != com.esusu.backend.loan.LoanStatus.REJECTED)) {
            tx.writeFinding(run, ReconciliationEntityType.LOAN, l.getId(),
                    ReconciliationFindingType.STATUS_MISMATCH,
                    ReconciliationSeverity.WARN,
                    localSnapshot(l),
                    "Monnify disbursement status=FAILED");
            count++;
        }
        if (d.amount() != null && amountMismatch(l.getPrincipal(), d.amount())) {
            tx.writeFinding(run, ReconciliationEntityType.LOAN, l.getId(),
                    ReconciliationFindingType.AMOUNT_MISMATCH,
                    ReconciliationSeverity.CRITICAL,
                    localSnapshot(l),
                    "Monnify amount=" + d.amount());
            count++;
        }
        return count;
    }

    // ------------------------------------------------------------------------
    // Comparison helpers
    // ------------------------------------------------------------------------

    private static boolean statusMismatchContribution(ContributionStatus local, String upstream) {
        if (upstream == null) return true;
        return switch (local) {
            case PAID, LATE -> !"PAID".equalsIgnoreCase(upstream);
            case PENDING -> !("PENDING".equalsIgnoreCase(upstream) || "OVERDUE".equalsIgnoreCase(upstream));
            case FAILED -> !"FAILED".equalsIgnoreCase(upstream);
            case REFUNDED -> false;  // ambiguous — treated as INFO if UPSTREAM_MISSING
        };
    }

    private static boolean statusMismatchPayout(PayoutStatus local, String upstream) {
        if (upstream == null) return true;
        return switch (local) {
            case COMPLETED -> !("SUCCESS".equalsIgnoreCase(upstream) || "PAID".equalsIgnoreCase(upstream));
            case FAILED -> !"FAILED".equalsIgnoreCase(upstream);
            case REVERSED -> !"REVERSED".equalsIgnoreCase(upstream);
            case PROCESSING, PENDING_AUTHORIZATION, SCHEDULED -> false;  // acceptable transitional gaps
        };
    }

    private static boolean amountMismatch(BigDecimal local, BigDecimal upstream) {
        if (local == null || upstream == null) return false;
        return local.subtract(upstream).abs().compareTo(AMOUNT_TOLERANCE) > 0;
    }

    /**
     * Wraps an upstream query so an {@link MonnifyApiException} becomes
     * an {@code UPSTREAM_ERROR} finding rather than aborting the whole
     * run. Returns:
     * <ul>
     *   <li>the {@link Optional} result on success (empty = not found upstream);</li>
     *   <li>{@code null} to signal the caller that a finding was already
     *       recorded and no further comparison should happen.</li>
     * </ul>
     */
    private <T> Optional<T> safeQuery(Supplier<Optional<T>> call,
                                       ReconciliationRun run,
                                       ReconciliationEntityType entityType, UUID entityId,
                                       String localState, String lookupSummary) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
            log.warn("Reconciliation upstream error for {}:{} {} -> {}",
                    entityType, entityId, lookupSummary, msg);
            tx.writeFinding(run, entityType, entityId,
                    ReconciliationFindingType.UPSTREAM_ERROR,
                    ReconciliationSeverity.WARN,
                    localState,
                    "Upstream error on " + lookupSummary + ": " + msg);
            return null;
        }
    }

    // ------------------------------------------------------------------------
    // Snapshot builders
    // ------------------------------------------------------------------------

    private static String localSnapshot(Contribution c) {
        return "id=" + c.getId()
                + " status=" + c.getStatus()
                + " amount=" + c.getAmount()
                + " paidAt=" + c.getPaidAt()
                + " ref=" + c.getMonnifyTransactionReference();
    }

    private static String localSnapshot(Payout p) {
        return "id=" + p.getId()
                + " status=" + p.getStatus()
                + " amount=" + p.getAmount()
                + " executedAt=" + p.getExecutedAt()
                + " ref=" + p.getMonnifyTransferReference();
    }

    private static String localSnapshot(Loan l) {
        return "id=" + l.getId()
                + " status=" + l.getStatus()
                + " principal=" + l.getPrincipal()
                + " disbursedAt=" + l.getDisbursedAt()
                + " ref=" + l.getMonnifyDisbursementReference();
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
