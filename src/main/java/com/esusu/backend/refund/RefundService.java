package com.esusu.backend.refund;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.contribution.Contribution;
import com.esusu.backend.contribution.ContributionRepository;
import com.esusu.backend.contribution.ContributionStatus;
import com.esusu.backend.group.Group;
import com.esusu.backend.ledger.LedgerService;
import com.esusu.backend.ledger.LedgerSourceType;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyRefundClient;
import com.esusu.backend.monnify.MonnifyRefundClient.RefundEnvelope;
import com.esusu.backend.refund.dto.CreateRefundRequest;
import com.esusu.backend.refund.dto.RefundResponse;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.esusu.backend.wallet.Wallet;
import com.esusu.backend.wallet.WalletService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Group-scoped refunds. Only the group creator can initiate. Refund
 * targets a specific {@link Contribution} that was collected via
 * Monnify — we require the contribution to have a
 * {@code monnifyTransactionReference} recorded (i.e. it was collected
 * through Checkout / DirectDebit / etc., not a manual mark).
 *
 * <h2>Money movement</h2>
 * On successful {@code initiate} from Monnify (IN_PROGRESS or COMPLETED
 * response), we:
 *  1. Debit the group wallet by the refund amount
 *  2. Write a REFUND ledger entry keyed by the refund reference for
 *     downstream idempotency
 *  3. Persist the refund row
 * All three happen inside the same {@code @Transactional} — if any
 * fails the debit and ledger entry roll back.
 *
 * <p>The contribution row itself is not modified — the payment did
 * happen and the ledger tells the full story via the REFUND entry.
 */
@Service
@Profile("!test")
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private static final String REFUND_REF_PREFIX = "esusu-refund-";

    /** Monnify's timestamp format on refund responses. */
    private static final DateTimeFormatter MONNIFY_DATE_FMT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy hh:mm:ss a", Locale.ENGLISH);

    private final RefundRepository refunds;
    private final ContributionRepository contributions;
    private final UserRepository users;
    private final MonnifyRefundClient client;
    private final WalletService walletService;
    private final LedgerService ledgerService;

    public RefundService(RefundRepository refunds,
                         ContributionRepository contributions,
                         UserRepository users,
                         MonnifyRefundClient client,
                         WalletService walletService,
                         LedgerService ledgerService) {
        this.refunds = refunds;
        this.contributions = contributions;
        this.users = users;
        this.client = client;
        this.walletService = walletService;
        this.ledgerService = ledgerService;
    }

    // ------------------------------------------------------------------------
    // Initiate
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "REFUND_INITIATE", entityType = "Refund")
    public RefundResponse initiate(AuthenticatedUser caller, UUID groupId, CreateRefundRequest req) {
        Contribution c = contributions.findById(req.contributionId()).orElseThrow(() ->
                new RefundOperationException("Contribution not found"));
        Group g = c.getGroup();
        if (!g.getId().equals(groupId)) {
            // Contribution is not in the group the URL claimed — hide.
            throw new RefundOperationException("Contribution not found");
        }
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new RefundOperationException("Contribution not found");
        }
        if (c.getStatus() != ContributionStatus.PAID && c.getStatus() != ContributionStatus.LATE) {
            throw new RefundOperationException(
                    "Only PAID/LATE contributions can be refunded (current: " + c.getStatus() + ")");
        }
        if (c.getMonnifyTransactionReference() == null || c.getMonnifyTransactionReference().isBlank()) {
            throw new RefundOperationException(
                    "Contribution has no Monnify transaction reference — nothing to refund via Monnify.");
        }

        BigDecimal amount = req.amount() != null ? req.amount() : c.getAmount();
        if (amount.compareTo(c.getAmount()) > 0) {
            throw new RefundOperationException(
                    "Refund amount exceeds contribution amount (" + c.getAmount() + ")");
        }

        // Reject if the group wallet doesn't have the funds — refunding
        // more than the group holds would break wallet invariants. This
        // is a rare edge case (usually the funds are still there since the
        // contribution just landed) but worth catching before Monnify sends
        // money we haven't got locally.
        Wallet groupWallet = walletService.ensureFor(g);
        if (groupWallet.getBalance().compareTo(amount) < 0) {
            throw new RefundOperationException(
                    "Group wallet balance (" + groupWallet.getBalance()
                            + ") is less than the refund amount. Payouts may have already drained the wallet.");
        }

        User initiator = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        Refund r = new Refund();
        r.setContributionId(c.getId());
        r.setGroup(g);
        r.setInitiatedBy(initiator);
        r.setRefundReference(REFUND_REF_PREFIX + UUID.randomUUID());
        r.setTransactionReference(c.getMonnifyTransactionReference());
        r.setAmount(amount);
        r.setReason(truncate(req.reason() == null ? "Refund requested" : req.reason(), 64));
        r.setCustomerNote(truncate(req.customerNote() == null ? "Esusu refund" : req.customerNote(), 16));
        r.setDestinationAccountNumber(blankToNull(req.destinationAccountNumber()));
        r.setDestinationAccountBankCode(blankToNull(req.destinationAccountBankCode()));
        r.setStatus(RefundStatus.PENDING);
        refunds.save(r);

        RefundEnvelope env;
        try {
            env = client.initiate(
                    r.getRefundReference(),
                    r.getTransactionReference(),
                    r.getAmount(),
                    r.getReason(),
                    r.getCustomerNote(),
                    r.getDestinationAccountNumber(),
                    r.getDestinationAccountBankCode()
            );
        } catch (MonnifyApiException e) {
            r.setStatus(RefundStatus.FAILED);
            r.setFailureReason(truncate(e.getResponseBody() == null ? e.getMessage() : e.getResponseBody(), 512));
            refunds.save(r);
            throw new RefundOperationException(
                    "Refund initiation failed at Monnify: "
                            + (e.getResponseBody() == null ? e.getMessage() : e.getResponseBody()), e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            r.setStatus(RefundStatus.FAILED);
            r.setFailureReason(env == null ? "no response" : env.responseMessage());
            refunds.save(r);
            throw new RefundOperationException(
                    "Refund rejected: " + (env == null ? "no response" : env.responseMessage()));
        }

        applyMonnifyBody(r, env.responseBody());

        // Debit the group wallet + write the REFUND ledger entry. The
        // ledger key is the refund reference so retries against the same
        // key are naturally idempotent.
        walletService.debit(groupWallet, r.getAmount());
        ledgerService.recordDebit(
                LedgerSourceType.REFUND,
                r.getId(),
                r.getAmount(),
                "Refund to " + (r.getDestinationAccountNumber() == null
                        ? "original payer"
                        : "acct " + maskAccount(r.getDestinationAccountNumber())),
                r.getRefundReference()
        );

        refunds.save(r);
        log.info("Refund initiated id={} groupId={} amount={} refundRef={} status={}",
                r.getId(), groupId, r.getAmount(), r.getRefundReference(), r.getStatus());
        return toResponse(r);
    }

    // ------------------------------------------------------------------------
    // Refresh status
    // ------------------------------------------------------------------------

    @Transactional
    public RefundResponse refreshStatus(AuthenticatedUser caller, UUID refundId) {
        Refund r = loadForCaller(caller, refundId);
        if (r.getStatus() == RefundStatus.COMPLETED
                || r.getStatus() == RefundStatus.FAILED
                || r.getStatus() == RefundStatus.REJECTED) {
            return toResponse(r);
        }
        RefundEnvelope env;
        try {
            env = client.get(r.getRefundReference());
        } catch (MonnifyApiException e) {
            throw new RefundOperationException("Status check failed at Monnify.", e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            return toResponse(r);
        }
        applyMonnifyBody(r, env.responseBody());
        refunds.save(r);
        return toResponse(r);
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public RefundResponse getById(AuthenticatedUser caller, UUID refundId) {
        return toResponse(loadForCaller(caller, refundId));
    }

    @Transactional(readOnly = true)
    public Page<RefundResponse> listByGroup(AuthenticatedUser caller, UUID groupId, Pageable pageable) {
        return refunds.findByGroupId(groupId, pageable)
                .map(r -> {
                    if (!r.getGroup().getCreator().getId().equals(caller.userId())) {
                        // Shouldn't happen for the standard admin path — belt & braces.
                        throw new RefundOperationException("Group not found");
                    }
                    return toResponse(r);
                });
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private Refund loadForCaller(AuthenticatedUser caller, UUID refundId) {
        Refund r = refunds.findById(refundId).orElseThrow(() ->
                new RefundOperationException("Refund not found"));
        boolean authorised = r.getGroup().getCreator().getId().equals(caller.userId())
                || r.getInitiatedBy().getId().equals(caller.userId());
        if (!authorised) {
            throw new RefundOperationException("Refund not found");
        }
        return r;
    }

    private void applyMonnifyBody(Refund r, MonnifyRefundClient.RefundBody body) {
        if (body.refundStatus() != null) {
            r.setMonnifyRefundStatus(body.refundStatus());
            r.setStatus(mapStatus(body.refundStatus()));
        }
        if (body.refundType() != null) r.setMonnifyRefundType(body.refundType());
        if (body.comment() != null) r.setMonnifyComment(truncate(body.comment(), 512));
        if (body.completedOn() != null) {
            Instant completed = parseMonnifyDate(body.completedOn());
            if (completed != null) r.setCompletedAt(completed);
        }
    }

    private static RefundStatus mapStatus(String raw) {
        if (raw == null) return RefundStatus.PENDING;
        return switch (raw.toUpperCase(Locale.ENGLISH)) {
            case "PENDING" -> RefundStatus.PENDING;
            case "IN_PROGRESS", "IN PROGRESS", "PROCESSING" -> RefundStatus.IN_PROGRESS;
            case "COMPLETED", "SUCCESS", "SUCCESSFUL" -> RefundStatus.COMPLETED;
            case "FAILED" -> RefundStatus.FAILED;
            default -> {
                log.warn("Unknown refund status from Monnify: {} — defaulting to IN_PROGRESS", raw);
                yield RefundStatus.IN_PROGRESS;
            }
        };
    }

    private static Instant parseMonnifyDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return MONNIFY_DATE_FMT.parse(s, LocalDateTime::from)
                    .atZone(ZoneId.of("UTC"))
                    .toInstant();
        } catch (Exception e) {
            log.warn("Unparseable refund date from Monnify: {}", s);
            return null;
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String maskAccount(String acc) {
        if (acc == null || acc.length() < 4) return "****";
        return "****" + acc.substring(acc.length() - 4);
    }

    private RefundResponse toResponse(Refund r) {
        return new RefundResponse(
                r.getId(),
                r.getContributionId(),
                r.getGroup().getId(),
                r.getInitiatedBy().getId(),
                r.getRefundReference(),
                r.getTransactionReference(),
                r.getAmount(),
                r.getReason(),
                r.getCustomerNote(),
                r.getDestinationAccountNumber(),
                r.getDestinationAccountBankCode(),
                r.getStatus(),
                r.getMonnifyRefundStatus(),
                r.getMonnifyRefundType(),
                r.getMonnifyComment(),
                r.getCompletedAt(),
                r.getFailureReason(),
                r.getCreatedAt()
        );
    }
}
