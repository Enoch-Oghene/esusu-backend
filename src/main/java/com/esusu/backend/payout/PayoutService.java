package com.esusu.backend.payout;

import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupMembership;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.GroupType;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.ledger.LedgerService;
import com.esusu.backend.ledger.LedgerSourceType;
import com.esusu.backend.notification.NotificationRequestedEvent;
import com.esusu.backend.notification.NotificationType;
import com.esusu.backend.payout.dto.PayoutResponse;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.BankAccount;
import com.esusu.backend.user.BankAccountRepository;
import com.esusu.backend.user.User;
import com.esusu.backend.wallet.Wallet;
import com.esusu.backend.wallet.WalletService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Payout orchestrator: schedule generation, execution, and audit writes.
 *
 * <p>Design choices for Phase 6:
 * <ul>
 *   <li><b>Schedule generation</b> is a one-shot action per group cycle:
 *       creator calls once, we insert one SCHEDULED payout per ACTIVE
 *       member (in {@code payoutOrder}) with amount =
 *       {@code contributionAmount x memberCount} and
 *       {@code scheduled_date} = projected date from the schedule
 *       computation. Re-generating is refused if any payouts already exist —
 *       the schedule is immutable once created.</li>
 *   <li><b>Payout method</b> is picked at generation time based on whether
 *       the recipient has an ACTIVE linked bank account: yes -> SINGLE_TRANSFER,
 *       no -> PAYCODE. Spec §6 notes paycode as the unbanked-recipient path.</li>
 *   <li><b>Diagnostic completion</b> ({@link #markCompleted}): sandbox-only
 *       bypass that:
 *       <ul>
 *         <li>Marks payout COMPLETED, stamps {@code executedAt}</li>
 *         <li>DEBITs the group wallet by {@code amount}</li>
 *         <li>CREDITs the recipient's personal wallet</li>
 *         <li>Writes TWO ledger rows referencing the same payout (double-entry:
 *             DEBIT for group side, CREDIT for recipient side)</li>
 *       </ul>
 *       Idempotent: a second call on COMPLETED is a no-op.
 *   </li>
 *   <li><b>Real execution</b> ({@link #execute}): calls Monnify Disbursement,
 *       transitions to PROCESSING (COMPLETED comes via webhook in Phase 9).
 *       Not exercised by the Phase 6 smoke test — merchant sandbox wallets
 *       need funding, which is a manual dashboard step. Wired here so
 *       Phase 9's webhook receiver has a real state to transition FROM.</li>
 * </ul>
 */
@Service
@Profile("!test")
public class PayoutService {

    private static final Logger log = LoggerFactory.getLogger(PayoutService.class);

    private static final String PAYOUT_REF_PREFIX = "esusu-payout-";

    private final PayoutRepository payouts;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final BankAccountRepository bankAccounts;
    private final WalletService walletService;
    private final LedgerService ledgerService;
    private final ApplicationEventPublisher events;

    public PayoutService(PayoutRepository payouts,
                         GroupRepository groups,
                         GroupMembershipRepository memberships,
                         BankAccountRepository bankAccounts,
                         WalletService walletService,
                         LedgerService ledgerService,
                         ApplicationEventPublisher events) {
        this.payouts = payouts;
        this.groups = groups;
        this.memberships = memberships;
        this.bankAccounts = bankAccounts;
        this.walletService = walletService;
        this.ledgerService = ledgerService;
        this.events = events;
    }

    // ------------------------------------------------------------------------
    // Generate schedule
    // ------------------------------------------------------------------------

    @Transactional
    @com.esusu.backend.audit.Auditable(action = "PAYOUT_SCHEDULE_GENERATE", entityType = "Group")
    public List<PayoutResponse> generateSchedule(AuthenticatedUser caller, UUID groupId) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new PayoutOperationException("Group not found"));
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new PayoutOperationException("Only the group creator can generate the payout schedule");
        }
        if (g.getType() != GroupType.ROTATING) {
            throw new PayoutOperationException(
                    "Payout schedule generation applies to ROTATING groups (this group is " + g.getType() + ")");
        }
        if (!payouts.findByGroupIdAndStatus(groupId, PayoutStatus.SCHEDULED).isEmpty()) {
            throw new PayoutOperationException(
                    "Payout schedule already exists for this group; regeneration is not supported in Phase 6");
        }

        List<GroupMembership> activeMembers = memberships.findByGroupIdAndStatusIn(
                groupId, List.of(MembershipStatus.ACTIVE));
        if (activeMembers.isEmpty()) {
            throw new PayoutOperationException("Group has no ACTIVE members");
        }

        List<GroupMembership> ordered = new ArrayList<>(activeMembers);
        ordered.sort(Comparator.comparing(GroupMembership::getPayoutOrder,
                Comparator.nullsLast(Comparator.naturalOrder())));

        // Each payout in a rotating group is contributionAmount x memberCount.
        BigDecimal perPayout = g.getContributionAmount()
                .multiply(BigDecimal.valueOf(activeMembers.size()));

        List<Payout> created = new ArrayList<>();
        for (GroupMembership m : ordered) {
            if (m.getPayoutOrder() == null) {
                // Skip anyone without a slot — creator has to set order first via Phase 4's endpoint.
                continue;
            }
            LocalDate scheduledDate = projectedPayoutDate(g, m.getPayoutOrder());
            Payout p = new Payout();
            p.setGroup(g);
            p.setRecipientUser(m.getUser());
            p.setAmount(perPayout);
            p.setScheduledDate(scheduledDate);
            p.setStatus(PayoutStatus.SCHEDULED);
            // Pick method based on whether recipient has a linked bank account.
            Optional<BankAccount> defaultAccount = bankAccounts.findByUserId(m.getUser().getId())
                    .stream().findFirst();
            if (defaultAccount.isPresent()) {
                p.setMethod(PayoutMethod.SINGLE_TRANSFER);
                p.setDestinationAccount(defaultAccount.get());
            } else {
                // No bank account -> paycode cash pickup. Spec §6 unbanked-recipient path.
                p.setMethod(PayoutMethod.PAYCODE);
            }
            payouts.save(p);
            created.add(p);
        }
        if (created.isEmpty()) {
            throw new PayoutOperationException(
                    "No members have a payout slot assigned yet - call PUT /groups/{id}/payout-order first");
        }
        log.info("Generated {} scheduled payouts for groupId={}", created.size(), groupId);
        return created.stream().map(this::toResponse).toList();
    }

    private LocalDate projectedPayoutDate(Group g, int payoutOrder) {
        int periodsElapsed = payoutOrder - 1;
        return switch (g.getFrequency()) {
            case DAILY -> g.getCycleStartDate().plusDays(periodsElapsed);
            case WEEKLY -> g.getCycleStartDate().plusWeeks(periodsElapsed);
            case MONTHLY -> g.getCycleStartDate().plusMonths(periodsElapsed);
        };
    }

    // ------------------------------------------------------------------------
    // Diagnostic mark-completed (sandbox only, invoked from diagnostics controller)
    // ------------------------------------------------------------------------

    /**
     * Bypass path used by the sandbox diagnostic. Real production is
     * {@link #execute} + webhook confirmation. This is the ONLY code path
     * that writes ledger entries + moves wallet balances for a payout in
     * Phase 6 — the real execute path leaves the payout in PROCESSING
     * and awaits the (Phase 9) webhook to complete it.
     */
    @Transactional
    public PayoutResponse markCompleted(UUID payoutId) {
        Payout p = payouts.findById(payoutId).orElseThrow(() ->
                new PayoutOperationException("Payout not found"));
        if (p.getStatus() == PayoutStatus.COMPLETED) {
            return toResponse(p);
        }
        if (p.getStatus() == PayoutStatus.FAILED || p.getStatus() == PayoutStatus.REVERSED) {
            throw new PayoutOperationException(
                    "Cannot mark payout in status " + p.getStatus() + " as COMPLETED");
        }

        p.setStatus(PayoutStatus.COMPLETED);
        p.setExecutedAt(Instant.now());
        payouts.save(p);

        // Wallet moves: group wallet DEBIT, recipient personal wallet CREDIT.
        Wallet groupWallet = walletService.ensureFor(p.getGroup());
        Wallet recipientWallet = walletService.ensureFor(p.getRecipientUser());
        walletService.debit(groupWallet, p.getAmount());
        walletService.credit(recipientWallet, p.getAmount());

        // Ledger: two rows for the same payout, distinguished by direction.
        // Double-entry preservation — sum across both is net-zero at
        // the audit level.
        ledgerService.recordDebit(
                LedgerSourceType.PAYOUT,
                p.getId(),
                p.getAmount(),
                "Payout from group " + p.getGroup().getName() + " (group side)",
                null
        );
        ledgerService.recordCredit(
                LedgerSourceType.PAYOUT,
                p.getId(),
                p.getAmount(),
                "Payout to " + p.getRecipientUser().getPhone() + " (recipient side)",
                null
        );

        log.info("Payout {} marked COMPLETED via diagnostic path", payoutId);

        // Notification: PAYOUT_COMPLETED to the recipient.
        events.publishEvent(new NotificationRequestedEvent(
                p.getRecipientUser().getId(),
                NotificationType.PAYOUT_COMPLETED,
                p.getId(),
                Map.of(
                        "amount", p.getAmount().stripTrailingZeros().toPlainString(),
                        "groupName", p.getGroup().getName()
                )
        ));

        return toResponse(p);
    }

    // ------------------------------------------------------------------------
    // Real Monnify execution — proof-of-life. Not exercised by Phase 6 smoke
    // test (needs funded sandbox wallet). Sets PROCESSING; webhook completes.
    // Placeholder: routing to Monnify Disbursement client omitted until we
    // wire the source-wallet configuration in a later phase.
    // ------------------------------------------------------------------------

    /**
     * Real execution entrypoint. Currently marks a payout as PROCESSING
     * and returns — the actual Monnify call is stubbed in Phase 6 because
     * merchant sandbox disbursement wallets require manual funding via
     * the Monnify dashboard. Phase 7 will wire the disbursement client in.
     */
    @Transactional
    @com.esusu.backend.security.txnpin.RequiresTransactionPin
    @com.esusu.backend.audit.Auditable(action = "PAYOUT_EXECUTE", entityType = "Payout")
    public PayoutResponse execute(AuthenticatedUser caller, UUID payoutId) {
        Payout p = payouts.findById(payoutId).orElseThrow(() ->
                new PayoutOperationException("Payout not found"));
        if (!p.getGroup().getCreator().getId().equals(caller.userId())) {
            throw new PayoutOperationException("Only the group creator can execute payouts");
        }
        if (p.getStatus() != PayoutStatus.SCHEDULED) {
            throw new PayoutOperationException(
                    "Only SCHEDULED payouts can be executed; this one is " + p.getStatus());
        }
        p.setStatus(PayoutStatus.PROCESSING);
        p.setMonnifyTransferReference(PAYOUT_REF_PREFIX + p.getId());
        payouts.save(p);
        log.info("Payout {} moved to PROCESSING (real Monnify call deferred to Phase 7)", payoutId);
        return toResponse(p);
    }

    // ------------------------------------------------------------------------
    // Webhook-driven state transitions (Phase 9)
    // ------------------------------------------------------------------------

    /**
     * Marks a payout FAILED — invoked by
     * {@code FailedDisbursementHandler} in response to Monnify's
     * {@code FAILED_DISBURSEMENT} webhook.
     *
     * <p>The real-execution path leaves the payout in PROCESSING WITHOUT
     * moving any balances (see {@link #execute} — the wallet debit
     * happens in {@link #markCompleted}). So the failure path is a pure
     * status flip plus failure-code capture; no ledger or wallet
     * reversal is required.
     *
     * <p>Idempotent: a second call on an already-FAILED payout is a no-op.
     * Guards against moving out of a terminal COMPLETED or REVERSED state
     * — those cases are real inconsistencies and the caller should alert
     * rather than silently overwrite.
     *
     * @param payoutId the payout to fail
     * @param failureCode Monnify response code (e.g. {@code "D06"}); may be null
     * @param failureReason human-readable message from Monnify; may be null
     */
    @Transactional
    public PayoutResponse markFailed(UUID payoutId, String failureCode, String failureReason) {
        Payout p = payouts.findById(payoutId).orElseThrow(() ->
                new PayoutOperationException("Payout not found"));
        if (p.getStatus() == PayoutStatus.FAILED) {
            return toResponse(p);
        }
        if (p.getStatus() == PayoutStatus.COMPLETED || p.getStatus() == PayoutStatus.REVERSED) {
            throw new PayoutOperationException(
                    "Cannot fail payout in terminal status " + p.getStatus());
        }
        p.setStatus(PayoutStatus.FAILED);
        p.setFailureCode(truncate(failureCode, 32));
        p.setFailureReason(truncate(failureReason, 512));
        payouts.save(p);
        log.warn("Payout {} FAILED code={} reason={}", payoutId, failureCode, failureReason);
        return toResponse(p);
    }

    /**
     * Marks a payout REVERSED and rolls back the wallet + ledger writes
     * that {@link #markCompleted} performed.
     *
     * <p>Double-entry preservation: the original completion wrote a DEBIT
     * on the group wallet and a CREDIT on the recipient's. Reversal
     * writes the mirror — CREDIT on the group side, DEBIT on the recipient
     * side — so the ledger sum across the four rows is still net-zero
     * for that payout id.
     *
     * <p>If the recipient's wallet has already spent the payout (their
     * available balance is below the payout amount), the debit throws
     * from {@link com.esusu.backend.wallet.WalletService#debit}. That
     * failure surfaces to the webhook processor as {@code processing_status=FAILED}
     * and requires manual admin intervention — auto-clawing back a
     * negative balance is a business decision, not a Phase 9 default.
     *
     * <p>Idempotent: a second call on an already-REVERSED payout is a no-op.
     *
     * @param payoutId the payout to reverse
     * @param reason reason from Monnify (recorded on the payout row)
     */
    @Transactional
    public PayoutResponse markReversed(UUID payoutId, String reason) {
        Payout p = payouts.findById(payoutId).orElseThrow(() ->
                new PayoutOperationException("Payout not found"));
        if (p.getStatus() == PayoutStatus.REVERSED) {
            return toResponse(p);
        }
        if (p.getStatus() != PayoutStatus.COMPLETED) {
            throw new PayoutOperationException(
                    "Only COMPLETED payouts can be reversed; this one is " + p.getStatus());
        }

        Wallet groupWallet = walletService.ensureFor(p.getGroup());
        Wallet recipientWallet = walletService.ensureFor(p.getRecipientUser());
        // Reverse the original balance moves.
        walletService.debit(recipientWallet, p.getAmount());
        walletService.credit(groupWallet, p.getAmount());

        // Mirror ledger rows so double-entry sum is preserved. Reference
        // is intentionally null — the original two rows already carry the
        // payout's monnify_transfer_reference (via the LedgerService
        // unique index), and a reversal is a distinct movement.
        ledgerService.recordCredit(
                LedgerSourceType.PAYOUT,
                p.getId(),
                p.getAmount(),
                "Reversal of payout to " + p.getRecipientUser().getPhone() + " (group side)",
                null
        );
        ledgerService.recordDebit(
                LedgerSourceType.PAYOUT,
                p.getId(),
                p.getAmount(),
                "Reversal of payout from group " + p.getGroup().getName() + " (recipient side)",
                null
        );

        p.setStatus(PayoutStatus.REVERSED);
        p.setFailureReason(truncate(reason, 512));
        payouts.save(p);
        log.warn("Payout {} REVERSED (reason={})", payoutId, reason);
        return toResponse(p);
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PayoutResponse getById(AuthenticatedUser caller, UUID payoutId) {
        Payout p = payouts.findById(payoutId).orElseThrow(() ->
                new PayoutOperationException("Payout not found"));
        boolean canSee = p.getRecipientUser().getId().equals(caller.userId())
                || p.getGroup().getCreator().getId().equals(caller.userId())
                || memberships.existsByGroupIdAndUserIdAndStatus(
                        p.getGroup().getId(), caller.userId(), MembershipStatus.ACTIVE);
        if (!canSee) {
            throw new PayoutOperationException("Payout not found");
        }
        return toResponse(p);
    }

    @Transactional(readOnly = true)
    public Page<PayoutResponse> listByGroup(AuthenticatedUser caller, UUID groupId, Pageable pageable) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new PayoutOperationException("Group not found"));
        boolean canSee = g.getCreator().getId().equals(caller.userId())
                || memberships.existsByGroupIdAndUserIdAndStatus(groupId, caller.userId(), MembershipStatus.ACTIVE);
        if (!canSee) {
            throw new PayoutOperationException("Group not found");
        }
        return payouts.findByGroupId(groupId, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<PayoutResponse> listMine(AuthenticatedUser caller, Pageable pageable) {
        return payouts.findByRecipientUserId(caller.userId(), pageable).map(this::toResponse);
    }

    // ------------------------------------------------------------------------

    private PayoutResponse toResponse(Payout p) {
        return new PayoutResponse(
                p.getId(),
                p.getGroup().getId(),
                p.getRecipientUser().getId(),
                p.getAmount(),
                p.getScheduledDate(),
                p.getExecutedAt(),
                p.getStatus(),
                p.getMethod(),
                p.getMonnifyTransferReference(),
                p.getPaycode(),
                p.getFailureCode(),
                p.getFailureReason(),
                p.getCreatedAt()
        );
    }
}
