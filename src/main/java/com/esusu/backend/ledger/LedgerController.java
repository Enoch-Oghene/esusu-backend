package com.esusu.backend.ledger;

import com.esusu.backend.contribution.Contribution;
import com.esusu.backend.contribution.ContributionRepository;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupOperationException;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.loan.LoanRepaymentRepository;
import com.esusu.backend.loan.LoanRepository;
import com.esusu.backend.payout.Payout;
import com.esusu.backend.payout.PayoutRepository;
import com.esusu.backend.security.AuthenticatedUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class LedgerController {

    private final LedgerTransactionRepository ledger;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final ContributionRepository contributions;
    private final PayoutRepository payouts;
    private final LoanRepository loans;
    private final LoanRepaymentRepository repayments;

    public LedgerController(LedgerTransactionRepository ledger,
                            GroupRepository groups,
                            GroupMembershipRepository memberships,
                            ContributionRepository contributions,
                            PayoutRepository payouts,
                            LoanRepository loans,
                            LoanRepaymentRepository repayments) {
        this.ledger = ledger;
        this.groups = groups;
        this.memberships = memberships;
        this.contributions = contributions;
        this.payouts = payouts;
        this.loans = loans;
        this.repayments = repayments;
    }

    @GetMapping("/groups/{groupId}/ledger")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public List<LedgerEntryResponse> forGroup(@AuthenticationPrincipal AuthenticatedUser caller,
                                              @PathVariable UUID groupId,
                                              @RequestParam(defaultValue = "50") int limit) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new GroupOperationException("Group not found"));
        boolean canSee = g.getCreator().getId().equals(caller.userId())
                || memberships.existsByGroupIdAndUserIdAndStatus(
                        groupId, caller.userId(), MembershipStatus.ACTIVE);
        if (!canSee) {
            throw new GroupOperationException("Group not found");
        }

        // Collect all contribution + payout + loan ids for the group.
        List<UUID> contribIds = contributions.findByGroupId(groupId,
                PageRequest.of(0, 500)).stream().map(c -> c.getId()).toList();
        List<UUID> payoutIds = payouts.findByGroupId(groupId,
                PageRequest.of(0, 500)).stream().map(p -> p.getId()).toList();
        List<UUID> loanIds = loans.findByGroupId(groupId,
                PageRequest.of(0, 500)).stream().map(l -> l.getId()).toList();
        // Loan repayment rows: fetch the repayment ids for those loans.
        List<UUID> repaymentIds = loanIds.isEmpty()
                ? List.of()
                : repayments.findByLoanIdIn(loanIds).stream().map(r -> r.getId()).toList();

        List<LedgerTransaction> all = new ArrayList<>();
        if (!contribIds.isEmpty()) {
            all.addAll(ledger.findBySourceEntityTypeAndSourceEntityIdIn(
                    LedgerSourceType.CONTRIBUTION, contribIds,
                    PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))
            ).getContent());
        }
        if (!payoutIds.isEmpty()) {
            all.addAll(ledger.findBySourceEntityTypeAndSourceEntityIdIn(
                    LedgerSourceType.PAYOUT, payoutIds,
                    PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))
            ).getContent());
        }
        if (!loanIds.isEmpty()) {
            all.addAll(ledger.findBySourceEntityTypeAndSourceEntityIdIn(
                    LedgerSourceType.LOAN_DISBURSEMENT, loanIds,
                    PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))
            ).getContent());
        }
        if (!repaymentIds.isEmpty()) {
            all.addAll(ledger.findBySourceEntityTypeAndSourceEntityIdIn(
                    LedgerSourceType.LOAN_REPAYMENT, repaymentIds,
                    PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))
            ).getContent());
        }
        // Merge-sort by createdAt DESC, truncate to limit.
        all.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));
        if (all.size() > limit) {
            all = all.subList(0, limit);
        }
        return all.stream().map(LedgerController::toResponse).toList();
    }

    @GetMapping("/users/me/ledger")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public List<LedgerEntryResponse> mine(@AuthenticationPrincipal AuthenticatedUser caller,
                                          @RequestParam(defaultValue = "50") int limit) {
        // Caller's contributions + payouts + loans.
        List<UUID> contribIds = contributions.findByUserId(caller.userId(),
                PageRequest.of(0, 500)).stream().map(c -> c.getId()).toList();
        List<UUID> payoutIds = payouts.findByRecipientUserId(caller.userId(),
                PageRequest.of(0, 500)).stream().map(p -> p.getId()).toList();
        List<UUID> loanIds = loans.findByUserId(caller.userId(),
                PageRequest.of(0, 500)).stream().map(l -> l.getId()).toList();
        List<UUID> repaymentIds = loanIds.isEmpty()
                ? List.of()
                : repayments.findByLoanIdIn(loanIds).stream().map(r -> r.getId()).toList();

        List<LedgerTransaction> all = new ArrayList<>();
        if (!contribIds.isEmpty()) {
            all.addAll(ledger.findBySourceEntityTypeAndSourceEntityIdIn(
                    LedgerSourceType.CONTRIBUTION, contribIds,
                    PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))
            ).getContent());
        }
        if (!payoutIds.isEmpty()) {
            // The user is the RECIPIENT of these payouts; they only see the CREDIT side.
            Set<UUID> payoutIdSet = new HashSet<>(payoutIds);
            List<LedgerTransaction> payoutRows = ledger.findBySourceEntityTypeAndSourceEntityIdIn(
                    LedgerSourceType.PAYOUT, payoutIds,
                    PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))
            ).getContent();
            for (LedgerTransaction lt : payoutRows) {
                if (lt.getDirection() == TransactionDirection.CREDIT && payoutIdSet.contains(lt.getSourceEntityId())) {
                    all.add(lt);
                }
            }
        }
        if (!loanIds.isEmpty()) {
            // The user is the BORROWER of these loans; they see the CREDIT side of
            // the disbursement (money coming in) - the DEBIT is the group's side.
            Set<UUID> loanIdSet = new HashSet<>(loanIds);
            List<LedgerTransaction> disbRows = ledger.findBySourceEntityTypeAndSourceEntityIdIn(
                    LedgerSourceType.LOAN_DISBURSEMENT, loanIds,
                    PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))
            ).getContent();
            for (LedgerTransaction lt : disbRows) {
                if (lt.getDirection() == TransactionDirection.CREDIT && loanIdSet.contains(lt.getSourceEntityId())) {
                    all.add(lt);
                }
            }
        }
        if (!repaymentIds.isEmpty()) {
            // Symmetric: on repayments the user sees the DEBIT side (money going out).
            Set<UUID> repaymentIdSet = new HashSet<>(repaymentIds);
            List<LedgerTransaction> repayRows = ledger.findBySourceEntityTypeAndSourceEntityIdIn(
                    LedgerSourceType.LOAN_REPAYMENT, repaymentIds,
                    PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))
            ).getContent();
            for (LedgerTransaction lt : repayRows) {
                if (lt.getDirection() == TransactionDirection.DEBIT && repaymentIdSet.contains(lt.getSourceEntityId())) {
                    all.add(lt);
                }
            }
        }
        all.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));
        if (all.size() > limit) {
            all = all.subList(0, limit);
        }
        return all.stream().map(LedgerController::toResponse).toList();
    }

    private static LedgerEntryResponse toResponse(LedgerTransaction lt) {
        return new LedgerEntryResponse(
                lt.getId(),
                lt.getSourceEntityType(),
                lt.getSourceEntityId(),
                lt.getAmount(),
                lt.getDirection(),
                lt.getStatus(),
                lt.getDescription(),
                lt.getMonnifyReference(),
                lt.getCreatedAt()
        );
    }

    public record LedgerEntryResponse(
            UUID id,
            LedgerSourceType sourceEntityType,
            UUID sourceEntityId,
            BigDecimal amount,
            TransactionDirection direction,
            LedgerTransactionStatus status,
            String description,
            String monnifyReference,
            Instant createdAt
    ) {
    }
}
