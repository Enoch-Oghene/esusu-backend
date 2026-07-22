package com.esusu.backend.contribution;

import com.esusu.backend.contribution.dto.ContributionResponse;
import com.esusu.backend.contribution.dto.CreateContributionRequest;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupMembership;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.ledger.LedgerService;
import com.esusu.backend.ledger.LedgerSourceType;
import com.esusu.backend.mandate.DirectDebitMandateService;
import com.esusu.backend.mandate.MandateOperationException;
import com.esusu.backend.mandate.dto.MandateDebitResponse;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyCheckoutClient;
import com.esusu.backend.savedcard.SavedCardOperationException;
import com.esusu.backend.savedcard.SavedCardService;
import com.esusu.backend.notification.NotificationRequestedEvent;
import com.esusu.backend.notification.NotificationType;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.trustscore.TrustScoreEventType;
import com.esusu.backend.trustscore.TrustScoreService;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.esusu.backend.wallet.Wallet;
import com.esusu.backend.wallet.WalletService;
import java.time.Instant;
import java.time.LocalDate;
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
public class ContributionService {

    private static final Logger log = LoggerFactory.getLogger(ContributionService.class);

    private static final String PAYMENT_REF_PREFIX = "esusu-contrib-";
    private static final String CHECKOUT_REDIRECT_URL = "https://sandbox.esusu.test/checkout/return";

    private final ContributionRepository contributions;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final UserRepository users;
    private final MonnifyCheckoutClient checkoutClient;
    private final WalletService walletService;
    private final LedgerService ledgerService;
    private final TrustScoreService trustScoreService;
    private final DirectDebitMandateService mandateService;
    private final SavedCardService savedCardService;
    private final ApplicationEventPublisher events;

    public ContributionService(ContributionRepository contributions,
                               GroupRepository groups,
                               GroupMembershipRepository memberships,
                               UserRepository users,
                               MonnifyCheckoutClient checkoutClient,
                               WalletService walletService,
                               LedgerService ledgerService,
                               TrustScoreService trustScoreService,
                               DirectDebitMandateService mandateService,
                               SavedCardService savedCardService,
                               ApplicationEventPublisher events) {
        this.contributions = contributions;
        this.groups = groups;
        this.memberships = memberships;
        this.users = users;
        this.checkoutClient = checkoutClient;
        this.walletService = walletService;
        this.ledgerService = ledgerService;
        this.trustScoreService = trustScoreService;
        this.mandateService = mandateService;
        this.savedCardService = savedCardService;
        this.events = events;
    }

    // ------------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------------

    @Transactional
    public ContributionResponse create(AuthenticatedUser caller, UUID groupId,
                                       CreateContributionRequest req) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new ContributionOperationException("Group not found"));
        if (g.getStatus() != GroupStatus.ACTIVE) {
            throw new ContributionOperationException(
                    "Cannot contribute to a group with status " + g.getStatus());
        }

        // Caller must be an ACTIVE member.
        GroupMembership m = memberships.findByGroupIdAndUserId(groupId, caller.userId())
                .orElseThrow(() -> new ContributionOperationException("You are not a member of this group"));
        if (m.getStatus() != MembershipStatus.ACTIVE) {
            throw new ContributionOperationException(
                    "Only ACTIVE members can contribute (your status is " + m.getStatus() + ")");
        }

        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        LocalDate dueDate = req.dueDate() != null ? req.dueDate() : LocalDate.now();

        Contribution c = new Contribution();
        c.setGroup(g);
        c.setUser(u);
        c.setAmount(g.getContributionAmount());
        c.setDueDate(dueDate);
        c.setStatus(ContributionStatus.PENDING);
        c.setPaymentMethod(req.paymentMethod());
        contributions.save(c);  // save first to obtain the UUID for the payment reference

        String checkoutUrl = null;
        if (req.paymentMethod() == PaymentMethod.CHECKOUT) {
            String paymentRef = PAYMENT_REF_PREFIX + c.getId();
            try {
                // Monnify's Init Transaction runs stricter validation than
                // Reserve Account: the customerEmail is checked against
                // standard email format (rejects leading '+' local part) and
                // customerName is validated against a name-like pattern that
                // rejects a raw phone number. Until Phase 6 collects real
                // display names during KYC, we synthesize sandbox-safe values
                // from the user id — this is only for the checkout page
                // display, not for identity.
                String shortId = u.getId().toString().substring(0, 8);
                String syntheticName = "Esusu Member " + shortId;
                String syntheticEmail = u.getEmail() != null
                        ? u.getEmail()
                        : "member-" + shortId + "@esusu.test";

                MonnifyCheckoutClient.InitTransactionEnvelope env = checkoutClient.initTransaction(
                        paymentRef,
                        g.getContributionAmount(),
                        syntheticName,
                        syntheticEmail,
                        "Contribution to " + g.getName(),
                        CHECKOUT_REDIRECT_URL
                );
                if (!env.requestSuccessful() || env.responseBody() == null
                        || env.responseBody().checkoutUrl() == null) {
                    throw new ContributionOperationException(
                            "Monnify Init Transaction returned no checkout URL: "
                                    + env.responseMessage());
                }
                c.setMonnifyTransactionReference(env.responseBody().transactionReference());
                contributions.save(c);
                checkoutUrl = env.responseBody().checkoutUrl();
            } catch (MonnifyApiException e) {
                // Roll back by re-throwing — @Transactional will unwind.
                log.warn("Monnify Init Transaction failed for contribution {}: {} ({})",
                        c.getId(), e.getStatus(), e.getMessage());
                // Include Monnify's response detail in the surfaced error.
                // In production a webhook-driven flow will refine this, but for
                // Phase 5's sandbox smoke path, transparency about the upstream
                // failure is worth more than a bland message.
                String detail = e.getResponseBody() != null && !e.getResponseBody().isBlank()
                        ? " Monnify said: " + e.getResponseBody()
                        : "";
                throw new ContributionOperationException(
                        "Payment provider rejected the transaction." + detail);
            }
        }
        // RESERVED_ACCOUNT: no upfront Monnify call. Payer transfers to their
        // group's reserved account; a webhook (Phase 9) or the sandbox
        // diagnostic marks this row PAID once the transfer lands.

        // DIRECT_DEBIT: pull the funds via the payer's ACTIVATED mandate.
        // A successful debit lands here synchronously, so we can transition
        // to PAID immediately (via markPaid — which credits the group wallet
        // and writes the CONTRIBUTION ledger CREDIT). If Monnify's debit
        // response is PENDING (rare) we leave the contribution PENDING and
        // a follow-up requery / webhook resolves it. On FAILED we throw so
        // the whole @Transactional unwinds and the caller sees the reason.
        if (req.paymentMethod() == PaymentMethod.DIRECT_DEBIT) {
            try {
                MandateDebitResponse debit = mandateService.debitForContribution(
                        u, c.getId(), g.getContributionAmount(), g.getName()
                );
                if (debit.monnifyTxnRef() != null) {
                    c.setMonnifyTransactionReference(debit.monnifyTxnRef());
                    contributions.save(c);
                }
                if (debit.status() == com.esusu.backend.mandate.MandateDebitStatus.SUCCESS) {
                    // markPaid handles the wallet credit + ledger + trust event + notification
                    // atomically. Nested @Transactional propagates the outer transaction.
                    markPaid(c.getId());
                } else if (debit.status() == com.esusu.backend.mandate.MandateDebitStatus.FAILED) {
                    c.setStatus(ContributionStatus.FAILED);
                    c.setFailureReason(debit.failureReason() == null
                            ? "Mandate debit failed"
                            : debit.failureReason().length() > 255
                                    ? debit.failureReason().substring(0, 255)
                                    : debit.failureReason());
                    contributions.save(c);
                    throw new ContributionOperationException(
                            "Direct debit failed: " + c.getFailureReason());
                }
                // else PENDING → leave the row PENDING; a requery will resolve.
            } catch (MandateOperationException e) {
                log.warn("Direct debit failed for contribution {}: {}", c.getId(), e.getMessage());
                throw new ContributionOperationException(e.getMessage());
            }
        }

        // CARD_TOKEN: charge the payer's saved (tokenized) card via
        // Monnify's charge-card-token endpoint. Synchronous — a
        // successful response lands us here with the money already
        // captured, so we transition to PAID immediately via markPaid
        // (which credits group wallet + writes CONTRIBUTION ledger CREDIT
        // + fires trust event + notification). If Monnify challenges
        // (rare: card issuer requiring OTP even on a saved token) we
        // surface the specific message so the frontend can prompt the
        // member to fall back to full CHECKOUT.
        if (req.paymentMethod() == PaymentMethod.CARD_TOKEN) {
            try {
                var result = savedCardService.chargeForContribution(
                        u, req.savedCardId(), c.getId(), g.getContributionAmount(), g.getName()
                );
                if (result.monnifyTransactionReference() != null) {
                    c.setMonnifyTransactionReference(result.monnifyTransactionReference());
                    contributions.save(c);
                }
                // Monnify's charge-card-token returns PAID synchronously
                // on the happy path — mark the row PAID via the standard flow.
                markPaid(c.getId());
            } catch (SavedCardOperationException e) {
                log.warn("Card token charge failed for contribution {}: {}", c.getId(), e.getMessage());
                c.setStatus(ContributionStatus.FAILED);
                c.setFailureReason(e.getMessage() != null && e.getMessage().length() > 255
                        ? e.getMessage().substring(0, 255)
                        : e.getMessage());
                contributions.save(c);
                throw new ContributionOperationException(e.getMessage());
            }
        }

        log.info("Contribution created id={} groupId={} userId={} method={} amount={}",
                c.getId(), groupId, caller.userId(), req.paymentMethod(), g.getContributionAmount());
        return toResponse(c, checkoutUrl);
    }

    // ------------------------------------------------------------------------
    // Read
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public ContributionResponse getById(AuthenticatedUser caller, UUID contributionId) {
        Contribution c = contributions.findById(contributionId).orElseThrow(() ->
                new ContributionOperationException("Contribution not found"));
        // Only the contributor themselves OR an ACTIVE co-member of the same group can view.
        if (!c.getUser().getId().equals(caller.userId())
                && !isMemberOf(c.getGroup().getId(), caller.userId())) {
            throw new ContributionOperationException("Contribution not found");
        }
        return toResponse(c, null);
    }

    @Transactional(readOnly = true)
    public Page<ContributionResponse> listByGroup(AuthenticatedUser caller, UUID groupId,
                                                  Pageable pageable) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new ContributionOperationException("Group not found"));
        // Any ACTIVE member of the group can see all contributions in it.
        // Non-members get a not-found rather than a 403 to avoid leaking existence.
        if (!g.getCreator().getId().equals(caller.userId())
                && !isMemberOf(groupId, caller.userId())) {
            throw new ContributionOperationException("Group not found");
        }
        return contributions.findByGroupId(groupId, pageable).map(c -> toResponse(c, null));
    }

    @Transactional(readOnly = true)
    public Page<ContributionResponse> listByCaller(AuthenticatedUser caller, Pageable pageable) {
        return contributions.findByUserId(caller.userId(), pageable).map(c -> toResponse(c, null));
    }

    // ------------------------------------------------------------------------
    // Mark paid (sandbox diagnostic path)
    // ------------------------------------------------------------------------

    /**
     * Flips a contribution to PAID / LATE and stamps {@code paidAt}. Called
     * from the sandbox diagnostic endpoint AND (in Phase 9) the webhook
     * receiver. Idempotent: a second call on an already-paid contribution
     * is a no-op.
     *
     * <p>Side-effects on successful transition (not on the idempotent no-op path):
     * <ul>
     *   <li>Credits the group's wallet by {@code amount}</li>
     *   <li>Writes a CONTRIBUTION ledger row (CREDIT direction), keyed by
     *       the contribution's Monnify reference where present so the
     *       Phase 9 webhook receiver's second attempt on the same
     *       reference is a safe no-op via the unique index</li>
     * </ul>
     */
    @Transactional
    public ContributionResponse markPaid(UUID contributionId) {
        Contribution c = contributions.findById(contributionId).orElseThrow(() ->
                new ContributionOperationException("Contribution not found"));
        if (c.getStatus() == ContributionStatus.PAID || c.getStatus() == ContributionStatus.LATE) {
            return toResponse(c, null);  // idempotent
        }
        if (c.getStatus() == ContributionStatus.FAILED) {
            throw new ContributionOperationException(
                    "Cannot mark FAILED contribution as PAID; create a new one instead.");
        }
        Instant now = Instant.now();
        c.setPaidAt(now);
        boolean late = now.isAfter(c.getDueDate().atTime(23, 59, 59).atZone(java.time.ZoneOffset.UTC).toInstant());
        c.setStatus(late ? ContributionStatus.LATE : ContributionStatus.PAID);
        contributions.save(c);

        // Credit the group's wallet and write the ledger audit row.
        Wallet groupWallet = walletService.ensureFor(c.getGroup());
        walletService.credit(groupWallet, c.getAmount());
        ledgerService.recordCredit(
                LedgerSourceType.CONTRIBUTION,
                c.getId(),
                c.getAmount(),
                "Contribution to group " + c.getGroup().getName(),
                c.getMonnifyTransactionReference()
        );

        // Fire the corresponding trust event. LATE contribution -> -1;
        // on-time or early -> +1. Phase 6 didn't wire this because the
        // TrustScoreService didn't exist yet; Phase 7 backfills the hook.
        trustScoreService.apply(c.getUser(),
                late ? TrustScoreEventType.LATE_PAYMENT : TrustScoreEventType.ON_TIME_PAYMENT,
                c.getId(),
                "Contribution to group " + c.getGroup().getName() + " " + (late ? "(late)" : "(on time)"));

        // Notification (Phase 8): CONTRIBUTION_RECEIVED to the contributor.
        // Published as a Spring event; NotificationEventListener catches it
        // AFTER commit so a failed transaction never fires a notification.
        events.publishEvent(new NotificationRequestedEvent(
                c.getUser().getId(),
                NotificationType.CONTRIBUTION_RECEIVED,
                c.getId(),
                Map.of(
                        "amount", c.getAmount().stripTrailingZeros().toPlainString(),
                        "groupName", c.getGroup().getName()
                )
        ));

        log.info("Contribution {} marked {} at {}", contributionId, c.getStatus(), now);
        return toResponse(c, null);
    }

    // ------------------------------------------------------------------------
    // Webhook-driven state transition (Phase 10): chargeback / reversal
    // ------------------------------------------------------------------------

    /**
     * Marks a previously-PAID contribution as {@link ContributionStatus#REFUNDED},
     * unwinding the wallet + ledger writes {@link #markPaid} performed,
     * and firing a {@code CONTRIBUTION_CHARGEBACK} trust-score event
     * against the contributor (spec §10).
     *
     * <p>Called from {@code ReversedTransactionHandler.handleContributionChargeback}
     * when Monnify fires a {@code REVERSED_TRANSACTION} webhook referencing
     * a contribution — typically a card-issuer chargeback that clawed back
     * the funds after we already credited the group wallet.
     *
     * <p>Only PAID / LATE contributions can be charged back. Reversing a
     * PENDING or FAILED contribution makes no sense (no money moved to
     * unwind); those throw.
     *
     * <p>The group-wallet DEBIT can fail if the group has already paid
     * out the funds (available balance below the contribution amount).
     * That surfaces to the webhook processor as FAILED for admin review
     * — auto-clawing back to a negative balance is a business decision
     * not a default.
     *
     * <p>Idempotent: a second call on an already-REFUNDED contribution
     * is a no-op.
     */
    @Transactional
    public ContributionResponse markChargeback(UUID contributionId, String reason) {
        Contribution c = contributions.findById(contributionId).orElseThrow(() ->
                new ContributionOperationException("Contribution not found"));
        if (c.getStatus() == ContributionStatus.REFUNDED) {
            return toResponse(c, null);
        }
        if (c.getStatus() != ContributionStatus.PAID && c.getStatus() != ContributionStatus.LATE) {
            throw new ContributionOperationException(
                    "Only PAID/LATE contributions can be charged back; this one is " + c.getStatus());
        }

        // Reverse the wallet write.
        Wallet groupWallet = walletService.ensureFor(c.getGroup());
        walletService.debit(groupWallet, c.getAmount());

        // Ledger reversal (DEBIT direction, ref null — original CREDIT
        // owns the monnify_transaction_reference via the ledger unique
        // index; this is a distinct movement).
        ledgerService.recordDebit(
                LedgerSourceType.CONTRIBUTION,
                c.getId(),
                c.getAmount(),
                "Chargeback of contribution to group " + c.getGroup().getName(),
                null
        );

        // Negative trust event — chargeback signal is stronger than a
        // simple late payment. Delta comes from TrustScoreService's
        // canonical mapping for CONTRIBUTION_CHARGEBACK (-10 at Phase 10).
        trustScoreService.apply(c.getUser(),
                TrustScoreEventType.CONTRIBUTION_CHARGEBACK,
                c.getId(),
                "Chargeback of contribution to group " + c.getGroup().getName()
                        + " (reason: " + (reason == null ? "n/a" : reason) + ")");

        c.setStatus(ContributionStatus.REFUNDED);
        c.setFailureReason(truncateFailureReason(reason));
        contributions.save(c);
        log.warn("Contribution {} marked REFUNDED via chargeback (reason={})", contributionId, reason);
        return toResponse(c, null);
    }

    private static String truncateFailureReason(String s) {
        // failure_reason column is VARCHAR(255)
        if (s == null) return null;
        return s.length() > 255 ? s.substring(0, 255) : s;
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private boolean isMemberOf(UUID groupId, UUID userId) {
        return memberships.existsByGroupIdAndUserIdAndStatus(groupId, userId, MembershipStatus.ACTIVE);
    }

    private ContributionResponse toResponse(Contribution c, String checkoutUrl) {
        return new ContributionResponse(
                c.getId(),
                c.getGroup().getId(),
                c.getUser().getId(),
                c.getAmount(),
                c.getDueDate(),
                c.getPaidAt(),
                c.getStatus(),
                c.getPaymentMethod(),
                c.getMonnifyTransactionReference(),
                checkoutUrl,
                computeTiming(c),
                c.getFailureReason(),
                c.getCreatedAt()
        );
    }

    private String computeTiming(Contribution c) {
        if (c.getPaidAt() == null) return null;
        LocalDate paidDate = c.getPaidAt().atZone(java.time.ZoneOffset.UTC).toLocalDate();
        if (paidDate.isBefore(c.getDueDate())) return "EARLY";
        if (paidDate.isEqual(c.getDueDate())) return "ON_TIME";
        return "LATE";
    }
}
