package com.esusu.backend.loan;

import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.ledger.LedgerService;
import com.esusu.backend.ledger.LedgerSourceType;
import com.esusu.backend.loan.dto.LoanRepaymentRequestBody;
import com.esusu.backend.loan.dto.LoanRequestBody;
import com.esusu.backend.loan.dto.LoanResponse;
import com.esusu.backend.notification.NotificationRequestedEvent;
import com.esusu.backend.notification.NotificationType;
import com.esusu.backend.observability.EsusuMetrics;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.trustscore.TrustScoreEventType;
import com.esusu.backend.trustscore.TrustScoreService;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.esusu.backend.wallet.Wallet;
import com.esusu.backend.wallet.WalletService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!test")
public class LoanService {

    private static final Logger log = LoggerFactory.getLogger(LoanService.class);

    private static final BigDecimal MAX_PRINCIPAL = new BigDecimal("100000.00");
    private static final BigDecimal ZERO_INTEREST = new BigDecimal("0.0000");

    private final LoanRepository loans;
    private final LoanRepaymentRepository repayments;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final UserRepository users;
    private final WalletService walletService;
    private final LedgerService ledgerService;
    private final TrustScoreService trustScoreService;
    private final ApplicationEventPublisher events;
    private final EsusuMetrics metrics;

    public LoanService(LoanRepository loans,
                       LoanRepaymentRepository repayments,
                       GroupRepository groups,
                       GroupMembershipRepository memberships,
                       UserRepository users,
                       WalletService walletService,
                       LedgerService ledgerService,
                       TrustScoreService trustScoreService,
                       ApplicationEventPublisher events,
                       EsusuMetrics metrics) {
        this.loans = loans;
        this.repayments = repayments;
        this.groups = groups;
        this.memberships = memberships;
        this.users = users;
        this.walletService = walletService;
        this.ledgerService = ledgerService;
        this.trustScoreService = trustScoreService;
        this.events = events;
        this.metrics = metrics;
    }

    // ------------------------------------------------------------------------
    // Request
    // ------------------------------------------------------------------------

    @Transactional
    @com.esusu.backend.audit.Auditable(action = "LOAN_REQUEST", entityType = "Loan")
    public LoanResponse request(AuthenticatedUser caller, UUID groupId, LoanRequestBody req) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new LoanOperationException("Group not found"));

        // Only ACTIVE members can request loans against a group.
        if (!memberships.existsByGroupIdAndUserIdAndStatus(
                groupId, caller.userId(), MembershipStatus.ACTIVE)) {
            throw new LoanOperationException("Only ACTIVE members of the group can request loans");
        }

        if (req.amount().compareTo(MAX_PRINCIPAL) > 0) {
            throw new LoanOperationException(
                    "Loan principal exceeds Phase 7 cap of " + MAX_PRINCIPAL);
        }

        User borrower = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        Loan loan = new Loan();
        loan.setUser(borrower);
        loan.setGroup(g);
        loan.setPrincipal(req.amount().setScale(4, RoundingMode.HALF_UP));
        loan.setInterestRate(ZERO_INTEREST);
        loan.setTermMonths(req.termMonths());
        loan.setStatus(LoanStatus.PENDING_APPROVAL);
        loans.save(loan);

        log.info("Loan requested id={} userId={} groupId={} principal={} termMonths={}",
                loan.getId(), caller.userId(), groupId, req.amount(), req.termMonths());
        return toResponse(loan, List.of());
    }

    // ------------------------------------------------------------------------
    // Approve / Reject
    // ------------------------------------------------------------------------

    @Transactional
    @com.esusu.backend.audit.Auditable(action = "LOAN_APPROVE", entityType = "Loan")
    public LoanResponse approve(AuthenticatedUser caller, UUID loanId) {
        Loan loan = mustFindLoan(loanId);
        if (loan.getGroup() == null || !loan.getGroup().getCreator().getId().equals(caller.userId())) {
            throw new LoanOperationException("Only the group creator can approve loans");
        }
        if (loan.getStatus() != LoanStatus.PENDING_APPROVAL) {
            throw new LoanOperationException(
                    "Only PENDING_APPROVAL loans can be approved; this one is " + loan.getStatus());
        }

        loan.setStatus(LoanStatus.APPROVED);
        loans.save(loan);

        // Build the installment schedule now. amount = principal / termMonths
        // with the last installment absorbing any decimal remainder.
        BigDecimal principal = loan.getPrincipal();
        int n = loan.getTermMonths();
        BigDecimal perInstallment = principal.divide(BigDecimal.valueOf(n), 4, RoundingMode.DOWN);
        BigDecimal accumulatedBeforeLast = perInstallment.multiply(BigDecimal.valueOf(n - 1L));
        BigDecimal lastInstallment = principal.subtract(accumulatedBeforeLast);

        LocalDate today = LocalDate.now();
        List<LoanRepayment> created = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            LoanRepayment r = new LoanRepayment();
            r.setLoan(loan);
            r.setInstallmentNumber(i);
            r.setDueDate(today.plusMonths(i));
            r.setAmount(i == n ? lastInstallment : perInstallment);
            r.setStatus(RepaymentStatus.PENDING);
            repayments.save(r);
            created.add(r);
        }

        trustScoreService.apply(loan.getUser(), TrustScoreEventType.LOAN_APPROVED,
                loan.getId(), "Loan approved: principal=" + principal);

        // Notification to borrower.
        events.publishEvent(new NotificationRequestedEvent(
                loan.getUser().getId(),
                NotificationType.LOAN_APPROVED,
                loan.getId(),
                Map.of(
                        "amount", principal.stripTrailingZeros().toPlainString(),
                        "groupName", loan.getGroup().getName(),
                        "termMonths", String.valueOf(n)
                )
        ));

        // Phase 13 metric: loan.request{outcome=approved} — MONITORING.md
        // uses this counter's approved/rejected ratio to track how the
        // trust-score gating rules behave over time. Emitted here (at
        // approval) rather than at request-creation so the metric matches
        // the docstring's "outcomes" vocabulary.
        metrics.loanRequest("approved");
        log.info("Loan {} approved with {} installments", loanId, created.size());
        return toResponse(loan, created);
    }

    @Transactional
    public LoanResponse reject(AuthenticatedUser caller, UUID loanId) {
        Loan loan = mustFindLoan(loanId);
        if (loan.getGroup() == null || !loan.getGroup().getCreator().getId().equals(caller.userId())) {
            throw new LoanOperationException("Only the group creator can reject loans");
        }
        if (loan.getStatus() != LoanStatus.PENDING_APPROVAL) {
            throw new LoanOperationException(
                    "Only PENDING_APPROVAL loans can be rejected; this one is " + loan.getStatus());
        }
        loan.setStatus(LoanStatus.REJECTED);
        loans.save(loan);
        // Phase 13 metric: loan.request{outcome=rejected}. Paired with the
        // approved counter to give MONITORING's approval-rate trend.
        metrics.loanRequest("rejected");
        log.info("Loan {} rejected", loanId);
        return toResponse(loan, repayments.findByLoanIdOrderByInstallmentNumberAsc(loanId));
    }

    // ------------------------------------------------------------------------
    // Disburse (real Monnify path — stubbed to PROCESSING like Phase 6)
    // ------------------------------------------------------------------------

    @Transactional
    @com.esusu.backend.security.txnpin.RequiresTransactionPin
    @com.esusu.backend.audit.Auditable(action = "LOAN_DISBURSE", entityType = "Loan")
    public LoanResponse disburse(AuthenticatedUser caller, UUID loanId) {
        Loan loan = mustFindLoan(loanId);
        if (loan.getGroup() == null || !loan.getGroup().getCreator().getId().equals(caller.userId())) {
            throw new LoanOperationException("Only the group creator can disburse loans");
        }
        if (loan.getStatus() != LoanStatus.APPROVED) {
            throw new LoanOperationException(
                    "Only APPROVED loans can be disbursed; this one is " + loan.getStatus());
        }
        loan.setMonnifyDisbursementReference("esusu-loan-" + loan.getId());
        loans.save(loan);
        log.info("Loan {} real-disburse called; Monnify wiring deferred to later phase", loanId);
        return toResponse(loan, repayments.findByLoanIdOrderByInstallmentNumberAsc(loanId));
    }

    // ------------------------------------------------------------------------
    // Diagnostic mark-disbursed (sandbox bypass — used by smoke test)
    // ------------------------------------------------------------------------

    /**
     * Bypass path used by the sandbox diagnostic. Moves group wallet
     * balance to borrower's personal wallet + writes double-entry ledger
     * rows (same pattern as {@code PayoutService.markCompleted}).
     * Idempotent: a second call on DISBURSED is a no-op.
     */
    @Transactional
    public LoanResponse markDisbursed(UUID loanId) {
        Loan loan = mustFindLoan(loanId);
        if (loan.getStatus() == LoanStatus.DISBURSED || loan.getStatus() == LoanStatus.REPAYING
                || loan.getStatus() == LoanStatus.REPAID) {
            return toResponse(loan, repayments.findByLoanIdOrderByInstallmentNumberAsc(loanId));
        }
        if (loan.getStatus() != LoanStatus.APPROVED) {
            throw new LoanOperationException(
                    "Only APPROVED loans can be marked DISBURSED; this one is " + loan.getStatus());
        }
        if (loan.getGroup() == null) {
            throw new LoanOperationException("Loan is not tied to a group");
        }

        Wallet groupWallet = walletService.ensureFor(loan.getGroup());
        Wallet borrowerWallet = walletService.ensureFor(loan.getUser());
        walletService.debit(groupWallet, loan.getPrincipal());
        walletService.credit(borrowerWallet, loan.getPrincipal());

        // Double-entry ledger rows referencing the loan.
        ledgerService.recordDebit(
                LedgerSourceType.LOAN_DISBURSEMENT,
                loan.getId(),
                loan.getPrincipal(),
                "Loan disbursement from group " + loan.getGroup().getName() + " (group side)",
                null
        );
        ledgerService.recordCredit(
                LedgerSourceType.LOAN_DISBURSEMENT,
                loan.getId(),
                loan.getPrincipal(),
                "Loan disbursement to " + loan.getUser().getPhone() + " (borrower side)",
                null
        );

        loan.setStatus(LoanStatus.DISBURSED);
        loan.setDisbursedAt(Instant.now());
        loans.save(loan);
        log.info("Loan {} marked DISBURSED via diagnostic path", loanId);

        // Notification to borrower - the funds landed in their wallet.
        events.publishEvent(new NotificationRequestedEvent(
                loan.getUser().getId(),
                NotificationType.LOAN_DISBURSED,
                loan.getId(),
                Map.of(
                        "amount", loan.getPrincipal().stripTrailingZeros().toPlainString(),
                        "groupName", loan.getGroup().getName()
                )
        ));

        return toResponse(loan, repayments.findByLoanIdOrderByInstallmentNumberAsc(loanId));
    }

    // ------------------------------------------------------------------------
    // Record a repayment (borrower calls this)
    // ------------------------------------------------------------------------

    @Transactional
    public LoanResponse recordRepayment(AuthenticatedUser caller, UUID loanId,
                                        LoanRepaymentRequestBody req) {
        Loan loan = mustFindLoan(loanId);
        if (!loan.getUser().getId().equals(caller.userId())) {
            throw new LoanOperationException("Only the borrower can record repayments on their loan");
        }
        if (loan.getStatus() != LoanStatus.DISBURSED && loan.getStatus() != LoanStatus.REPAYING) {
            throw new LoanOperationException(
                    "Repayments only accepted for DISBURSED/REPAYING loans; this one is " + loan.getStatus());
        }

        LoanRepayment installment = repayments.findByLoanIdAndInstallmentNumber(
                loanId, req.installmentNumber()).orElseThrow(() ->
                new LoanOperationException(
                        "Installment " + req.installmentNumber() + " not found"));
        if (installment.getStatus() == RepaymentStatus.PAID
                || installment.getStatus() == RepaymentStatus.LATE) {
            throw new LoanOperationException(
                    "Installment " + req.installmentNumber() + " already paid");
        }

        // Move funds: borrower personal wallet DEBIT -> group wallet CREDIT.
        Wallet borrowerWallet = walletService.ensureFor(loan.getUser());
        Wallet groupWallet = walletService.ensureFor(loan.getGroup());
        walletService.debit(borrowerWallet, installment.getAmount());
        walletService.credit(groupWallet, installment.getAmount());

        Instant now = Instant.now();
        LocalDate today = LocalDate.now();
        boolean paidLate = today.isAfter(installment.getDueDate());
        installment.setPaidAt(now);
        installment.setStatus(paidLate ? RepaymentStatus.LATE : RepaymentStatus.PAID);
        repayments.save(installment);

        // Ledger: two rows for the repayment. Same double-entry as loan
        // disbursement, opposite direction on each side.
        ledgerService.recordDebit(
                LedgerSourceType.LOAN_REPAYMENT,
                installment.getId(),
                installment.getAmount(),
                "Loan repayment installment " + installment.getInstallmentNumber() + " (borrower side)",
                null
        );
        ledgerService.recordCredit(
                LedgerSourceType.LOAN_REPAYMENT,
                installment.getId(),
                installment.getAmount(),
                "Loan repayment installment " + installment.getInstallmentNumber() + " (group side)",
                null
        );

        // Trust events.
        trustScoreService.apply(loan.getUser(),
                paidLate ? TrustScoreEventType.LATE_PAYMENT : TrustScoreEventType.ON_TIME_PAYMENT,
                installment.getId(),
                "Loan repayment installment " + installment.getInstallmentNumber()
                        + " " + (paidLate ? "(late)" : "(on time)"));

        // Loan lifecycle transition.
        if (loan.getStatus() == LoanStatus.DISBURSED) {
            loan.setStatus(LoanStatus.REPAYING);
            loans.save(loan);
        }

        // If all installments paid, transition to REPAID + fire bonus.
        List<LoanRepayment> all = repayments.findByLoanIdOrderByInstallmentNumberAsc(loanId);
        boolean allPaid = all.stream().allMatch(r ->
                r.getStatus() == RepaymentStatus.PAID || r.getStatus() == RepaymentStatus.LATE);
        if (allPaid) {
            loan.setStatus(LoanStatus.REPAID);
            loans.save(loan);
            trustScoreService.apply(loan.getUser(), TrustScoreEventType.LOAN_REPAID,
                    loan.getId(), "Loan fully repaid: principal=" + loan.getPrincipal());

            // Notification: congratulate the borrower on full repayment.
            events.publishEvent(new NotificationRequestedEvent(
                    loan.getUser().getId(),
                    NotificationType.LOAN_REPAID,
                    loan.getId(),
                    Map.of("groupName", loan.getGroup().getName())
            ));

            log.info("Loan {} fully REPAID by {}", loanId, caller.userId());
        }

        return toResponse(loan, all);
    }

    // ------------------------------------------------------------------------
    // Webhook-driven state transition (Phase 10): disbursement reversal
    // ------------------------------------------------------------------------

    /**
     * Marks a loan {@link LoanStatus#DISBURSEMENT_REVERSED} and rolls back
     * the wallet + ledger writes {@link #markDisbursed} performed
     * (spec §10). Invoked from
     * {@code ReversedTransactionHandler.handleLoanReversal}.
     *
     * <p>Double-entry preservation mirrors payout reversal: original
     * disbursement wrote group DEBIT + borrower CREDIT; reversal writes
     * group CREDIT + borrower DEBIT, so the ledger sum across the four
     * rows is net-zero.
     *
     * <p><b>Phase 10 scope decision:</b> only {@link LoanStatus#DISBURSED}
     * loans can be reversed. A loan in {@link LoanStatus#REPAYING} has
     * already had partial repayments come in via
     * {@link #recordRepayment} — reversing the principal alongside
     * unreversed repayments would leave a tangled state that requires
     * human judgment. Those cases throw and land the webhook row as
     * FAILED for admin review.
     *
     * <p>If the borrower has already spent the principal (available
     * balance below principal), the debit throws from
     * {@link com.esusu.backend.wallet.WalletService#debit}. That surfaces
     * to the webhook processor as {@code processing_status=FAILED} —
     * auto-clawing back to a negative balance is a business decision,
     * not a default.
     *
     * <p>Idempotent: a second call on an already-reversed loan is a no-op.
     */
    @Transactional
    public LoanResponse markDisbursementReversed(UUID loanId, String reason) {
        Loan loan = mustFindLoan(loanId);
        if (loan.getStatus() == LoanStatus.DISBURSEMENT_REVERSED) {
            return toResponse(loan, repayments.findByLoanIdOrderByInstallmentNumberAsc(loanId));
        }
        if (loan.getStatus() != LoanStatus.DISBURSED) {
            throw new LoanOperationException(
                    "Only DISBURSED loans can be reversed; this one is " + loan.getStatus()
                            + " (repayments already booked would require manual reconciliation)");
        }
        if (loan.getGroup() == null) {
            throw new LoanOperationException(
                    "Loan " + loanId + " has no group — cannot reverse disbursement");
        }

        Wallet groupWallet = walletService.ensureFor(loan.getGroup());
        Wallet borrowerWallet = walletService.ensureFor(loan.getUser());
        // Mirror the original wallet moves.
        walletService.debit(borrowerWallet, loan.getPrincipal());
        walletService.credit(groupWallet, loan.getPrincipal());

        // Mirror ledger rows. Reference intentionally null — the two
        // original rows own the loan's monnify_disbursement_reference
        // via LedgerService's unique index; a reversal is a distinct
        // movement pair.
        ledgerService.recordCredit(
                LedgerSourceType.LOAN_DISBURSEMENT,
                loan.getId(),
                loan.getPrincipal(),
                "Reversal of loan disbursement to " + loan.getUser().getPhone() + " (group side)",
                null
        );
        ledgerService.recordDebit(
                LedgerSourceType.LOAN_DISBURSEMENT,
                loan.getId(),
                loan.getPrincipal(),
                "Reversal of loan disbursement from group " + loan.getGroup().getName() + " (borrower side)",
                null
        );

        loan.setStatus(LoanStatus.DISBURSEMENT_REVERSED);
        loans.save(loan);
        log.warn("Loan {} disbursement REVERSED (reason={})", loanId, reason);
        return toResponse(loan, repayments.findByLoanIdOrderByInstallmentNumberAsc(loanId));
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public LoanResponse getById(AuthenticatedUser caller, UUID loanId) {
        Loan loan = mustFindLoan(loanId);
        boolean canSee = loan.getUser().getId().equals(caller.userId())
                || (loan.getGroup() != null && loan.getGroup().getCreator().getId().equals(caller.userId()))
                || (loan.getGroup() != null
                        && memberships.existsByGroupIdAndUserIdAndStatus(
                                loan.getGroup().getId(), caller.userId(), MembershipStatus.ACTIVE));
        if (!canSee) {
            throw new LoanOperationException("Loan not found");
        }
        return toResponse(loan, repayments.findByLoanIdOrderByInstallmentNumberAsc(loanId));
    }

    @Transactional(readOnly = true)
    public Page<LoanResponse> listByGroup(AuthenticatedUser caller, UUID groupId, Pageable pageable) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new LoanOperationException("Group not found"));
        boolean canSee = g.getCreator().getId().equals(caller.userId())
                || memberships.existsByGroupIdAndUserIdAndStatus(
                        groupId, caller.userId(), MembershipStatus.ACTIVE);
        if (!canSee) {
            throw new LoanOperationException("Group not found");
        }
        return loans.findByGroupId(groupId, pageable)
                .map(l -> toResponse(l, repayments.findByLoanIdOrderByInstallmentNumberAsc(l.getId())));
    }

    @Transactional(readOnly = true)
    public Page<LoanResponse> listMine(AuthenticatedUser caller, Pageable pageable) {
        return loans.findByUserId(caller.userId(), pageable)
                .map(l -> toResponse(l, repayments.findByLoanIdOrderByInstallmentNumberAsc(l.getId())));
    }

    // ------------------------------------------------------------------------

    private Loan mustFindLoan(UUID loanId) {
        return loans.findById(loanId).orElseThrow(() ->
                new LoanOperationException("Loan not found"));
    }

    private LoanResponse toResponse(Loan loan, List<LoanRepayment> installments) {
        List<LoanResponse.LoanRepaymentResponse> rr = installments.stream()
                .map(r -> new LoanResponse.LoanRepaymentResponse(
                        r.getId(),
                        r.getInstallmentNumber(),
                        r.getDueDate(),
                        r.getAmount(),
                        r.getPaidAt(),
                        r.getStatus()))
                .toList();
        return new LoanResponse(
                loan.getId(),
                loan.getUser().getId(),
                loan.getGroup() != null ? loan.getGroup().getId() : null,
                loan.getPrincipal(),
                loan.getInterestRate(),
                loan.getTermMonths(),
                loan.getStatus(),
                loan.getDisbursedAt(),
                loan.getMonnifyDisbursementReference(),
                loan.getMissedRepaymentCount(),
                loan.getCreatedAt(),
                rr
        );
    }
}
