package com.esusu.backend.bill;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.bill.dto.BillPaymentResponse;
import com.esusu.backend.bill.dto.ValidateBillRequest;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.ledger.LedgerService;
import com.esusu.backend.ledger.LedgerSourceType;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyBillsClient;
import com.esusu.backend.monnify.MonnifyBillsClient.ValidateCustomerEnvelope;
import com.esusu.backend.monnify.MonnifyBillsClient.VendEnvelope;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.esusu.backend.wallet.Wallet;
import com.esusu.backend.wallet.WalletService;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bills Payment domain service — the ajo-embedded flavour of Monnify's
 * Value-Added-Services layer (Cheat Sheet §5). Backs two user stories:
 *
 * <ul>
 *   <li><b>Group pays a member's utility as a rotation benefit</b>
 *       ({@link BillPaymentSource#GROUP_WALLET}) — the group creator picks
 *       a member (implicit: they initiate on the member's behalf), picks a
 *       biller, validates the identifier, then vends. The <em>group</em>
 *       wallet is debited and a {@code BILL_PAYMENT} ledger DEBIT row is
 *       written on the group's ledger.</li>
 *   <li><b>Member pays their own bill from their personal wallet</b>
 *       ({@link BillPaymentSource#PERSONAL_WALLET}) — same wizard, but
 *       the user's own wallet is debited.</li>
 * </ul>
 *
 * <h2>State machine</h2>
 * <pre>
 *   [initiateAndValidate]   →  PENDING_VALIDATION → VALIDATED
 *   [vend]                  →  VALIDATED           → PROCESSING → COMPLETED
 *                              on Monnify failure  → FAILED
 * </pre>
 *
 * <h2>Idempotency</h2>
 * <p>{@code vendReference} is our merchant-supplied key on the Monnify
 * vend call, derived deterministically from the {@code BillPayment.id}
 * so the same row can only vend once. The DB has a partial unique index
 * on that column; retries land on the same row.
 *
 * <h2>Money flow</h2>
 * <p>The wallet debit and the Monnify vend happen inside one
 * {@code @Transactional} — if the vend throws, the debit rolls back.
 * Monnify's own idempotency on our {@code vendReference} handles the
 * "we got debited but never heard back" edge case: a follow-up
 * {@link #requery} against the same reference returns the original
 * transaction rather than double-billing.
 */
@Service
@Profile("!test")
public class BillPaymentService {

    private static final Logger log = LoggerFactory.getLogger(BillPaymentService.class);

    /** Prefix identifies the merchant + endpoint on the Monnify side. */
    private static final String VEND_REF_PREFIX = "esusu-bill-";

    private final BillPaymentRepository bills;
    private final UserRepository users;
    private final GroupRepository groups;
    private final MonnifyBillsClient billsClient;
    private final WalletService walletService;
    private final LedgerService ledgerService;

    public BillPaymentService(BillPaymentRepository bills,
                              UserRepository users,
                              GroupRepository groups,
                              MonnifyBillsClient billsClient,
                              WalletService walletService,
                              LedgerService ledgerService) {
        this.bills = bills;
        this.users = users;
        this.groups = groups;
        this.billsClient = billsClient;
        this.walletService = walletService;
        this.ledgerService = ledgerService;
    }

    // ------------------------------------------------------------------------
    // Discovery — pass-throughs to Monnify. Kept here so controllers don't
    // depend directly on the Monnify client.
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public MonnifyBillsClient.CategoriesEnvelope listCategories() {
        return billsClient.listCategories();
    }

    @Transactional(readOnly = true)
    public MonnifyBillsClient.BillersEnvelope listBillers(String categoryCode) {
        return billsClient.listBillers(categoryCode);
    }

    @Transactional(readOnly = true)
    public MonnifyBillsClient.ProductsEnvelope listProducts(String billerCode) {
        if (billerCode == null || billerCode.isBlank()) {
            throw new BillPaymentOperationException("billerCode is required");
        }
        return billsClient.listProducts(billerCode);
    }

    // ------------------------------------------------------------------------
    // Step 1 — create + validate
    // ------------------------------------------------------------------------

    /**
     * Creates a {@link BillPayment} row and immediately validates the
     * customer identifier against the biller. Returns the row in
     * {@code VALIDATED} state (or throws on validation failure — no row
     * is left dangling in that case, the transaction rolls back).
     */
    @Transactional
    @Auditable(action = "BILL_VALIDATE", entityType = "BillPayment")
    public BillPaymentResponse initiateAndValidate(AuthenticatedUser caller,
                                                   ValidateBillRequest req) {
        if (req.paymentSource() == BillPaymentSource.GROUP_WALLET && req.groupId() == null) {
            throw new BillPaymentOperationException(
                    "groupId is required for GROUP_WALLET bills");
        }
        if (req.paymentSource() == BillPaymentSource.PERSONAL_WALLET && req.groupId() != null) {
            throw new BillPaymentOperationException(
                    "groupId must not be set for PERSONAL_WALLET bills");
        }

        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        // Group authorization: for GROUP_WALLET flows only the group
        // creator can initiate — the group's wallet is going to be
        // debited, so treat this the same way payouts are gated.
        Group g = null;
        if (req.paymentSource() == BillPaymentSource.GROUP_WALLET) {
            g = groups.findById(req.groupId()).orElseThrow(() ->
                    new BillPaymentOperationException("Group not found"));
            if (g.getStatus() != GroupStatus.ACTIVE) {
                throw new BillPaymentOperationException(
                        "Group is not ACTIVE (status=" + g.getStatus() + ")");
            }
            if (!g.getCreator().getId().equals(caller.userId())) {
                throw new BillPaymentOperationException(
                        "Only the group creator can spend from the group wallet");
            }
        }

        BillPayment bp = new BillPayment();
        bp.setUser(u);
        bp.setGroup(g);
        bp.setPaymentSource(req.paymentSource());
        bp.setBillerType(req.billerType());
        bp.setBillerCode(req.billerCode());
        bp.setProductCode(req.productCode());
        bp.setCustomerReference(req.customerReference());
        bp.setAmount(req.amount());
        bp.setStatus(BillPaymentStatus.PENDING_VALIDATION);
        bills.save(bp);

        // Call Monnify validate-customer. Failure here rolls the row back.
        ValidateCustomerEnvelope env;
        try {
            env = billsClient.validateCustomer(req.productCode(), req.customerReference());
        } catch (MonnifyApiException e) {
            log.warn("Bill validate failed billerCode={} productCode={} customerRef={} httpStatus={} body={}",
                    req.billerCode(), req.productCode(), req.customerReference(), e.getStatus(), e.getResponseBody());
            String detail = e.getResponseBody() != null && !e.getResponseBody().isBlank()
                    ? " Monnify said: " + e.getResponseBody()
                    : "";
            throw new BillPaymentOperationException(
                    "Biller validation failed." + detail, e);
        }

        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            String msg = env == null ? "no response" : env.responseMessage();
            throw new BillPaymentOperationException("Biller validation rejected: " + msg);
        }

        bp.setCustomerName(env.responseBody().customerName());
        if (env.responseBody().vendInstruction() != null
                && env.responseBody().vendInstruction().requireValidationRef()) {
            bp.setValidationReference(env.responseBody().vendInstruction().validationReference());
        }
        bp.setValidatedAt(Instant.now());
        bp.setStatus(BillPaymentStatus.VALIDATED);
        bills.save(bp);

        log.info("BillPayment validated id={} billerCode={} productCode={} customerName={}",
                bp.getId(), bp.getBillerCode(), bp.getProductCode(), bp.getCustomerName());
        return toResponse(bp);
    }

    // ------------------------------------------------------------------------
    // Step 2 — vend
    // ------------------------------------------------------------------------

    /**
     * Debits the funding wallet and calls Monnify vend. Atomic:
     * a vend failure rolls back the wallet debit. Monnify's own
     * idempotency on {@code vendReference} guards against the
     * "debited then didn't hear back" case — the caller can safely
     * retry.
     */
    @Transactional
    @Auditable(action = "BILL_VEND", entityType = "BillPayment")
    public BillPaymentResponse vend(AuthenticatedUser caller, UUID billId) {
        BillPayment bp = bills.findById(billId).orElseThrow(() ->
                new BillPaymentOperationException("Bill not found"));

        // Access control: initiator can vend a personal bill; group creator
        // can vend a group bill. Anyone else gets a not-found to avoid leaking
        // existence.
        if (!authorizedFor(caller, bp)) {
            throw new BillPaymentOperationException("Bill not found");
        }

        if (bp.getStatus() == BillPaymentStatus.COMPLETED) {
            return toResponse(bp);  // idempotent
        }
        if (bp.getStatus() != BillPaymentStatus.VALIDATED) {
            throw new BillPaymentOperationException(
                    "Bill must be in VALIDATED state to vend (current: " + bp.getStatus() + ")");
        }

        // Debit the right wallet up-front, inside the same transaction as
        // the vend call. If Monnify throws, the debit rolls back.
        Wallet fundingWallet;
        if (bp.getPaymentSource() == BillPaymentSource.GROUP_WALLET) {
            fundingWallet = walletService.ensureFor(bp.getGroup());
        } else {
            fundingWallet = walletService.ensureFor(bp.getUser());
        }

        try {
            walletService.debit(fundingWallet, bp.getAmount());
        } catch (IllegalStateException insufficient) {
            // Convert insufficient-balance to the domain exception with a
            // clear message. Row stays VALIDATED so the caller can top up
            // and retry.
            throw new BillPaymentOperationException(
                    "Insufficient wallet balance for this bill (" + insufficient.getMessage() + ")");
        }

        bp.setStatus(BillPaymentStatus.PROCESSING);
        String vendRef = bp.getVendReference();
        if (vendRef == null) {
            vendRef = VEND_REF_PREFIX + bp.getId();
            bp.setVendReference(vendRef);
        }
        bills.save(bp);

        // Fire Monnify vend. On exception the whole @Transactional unwinds.
        String email = bp.getUser().getEmail() != null
                ? bp.getUser().getEmail()
                : "member-" + bp.getUser().getId().toString().substring(0, 8) + "@esusu.test";
        VendEnvelope env;
        try {
            env = billsClient.vend(
                    bp.getProductCode(),
                    bp.getCustomerReference(),
                    bp.getAmount(),
                    bp.getValidationReference(),
                    email,
                    vendRef
            );
        } catch (MonnifyApiException e) {
            log.warn("Monnify vend failed billId={} status={} body={}", billId, e.getStatus(), e.getResponseBody());
            String detail = e.getResponseBody() != null && !e.getResponseBody().isBlank()
                    ? " Monnify said: " + e.getResponseBody()
                    : "";
            throw new BillPaymentOperationException(
                    "Bill vend failed at Monnify." + detail, e);
        }

        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            throw new BillPaymentOperationException(
                    "Monnify vend rejected: " + (env == null ? "no response" : env.responseMessage()));
        }

        bp.setMonnifyReference(env.responseBody().transactionReference());
        bp.setDeliveryToken(env.responseBody().description());
        String vendStatus = env.responseBody().vendStatus();
        if ("SUCCESS".equalsIgnoreCase(vendStatus)) {
            bp.setStatus(BillPaymentStatus.COMPLETED);
            bp.setCompletedAt(Instant.now());
        } else if ("IN_PROGRESS".equalsIgnoreCase(vendStatus)) {
            // Leave in PROCESSING; caller polls requery. We don't refund
            // the wallet debit — the funds are legitimately in flight.
            log.info("BillPayment {} left in PROCESSING (Monnify returned IN_PROGRESS)", billId);
        } else {
            bp.setStatus(BillPaymentStatus.FAILED);
            bp.setFailureReason(truncate(env.responseBody().description(), 512));
            // Terminal FAILED: the wallet debit is unwound by throwing, so
            // downstream can see the row and know money didn't move.
            bills.save(bp);
            throw new BillPaymentOperationException(
                    "Bill vend returned failed status from biller: " + env.responseBody().description());
        }

        // Record the debit in the ledger (BILL_PAYMENT direction=DEBIT).
        // Keyed by the Monnify transaction reference for idempotency on
        // the ledger side too — a future webhook processor won't create
        // a duplicate row.
        ledgerService.recordDebit(
                LedgerSourceType.BILL_PAYMENT,
                bp.getId(),
                bp.getAmount(),
                describeLedgerLine(bp),
                bp.getMonnifyReference()
        );

        bills.save(bp);
        log.info("BillPayment {} completed monnifyRef={} status={}", billId, bp.getMonnifyReference(), bp.getStatus());
        return toResponse(bp);
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public BillPaymentResponse getById(AuthenticatedUser caller, UUID billId) {
        BillPayment bp = bills.findById(billId).orElseThrow(() ->
                new BillPaymentOperationException("Bill not found"));
        if (!authorizedFor(caller, bp)) {
            throw new BillPaymentOperationException("Bill not found");
        }
        return toResponse(bp);
    }

    @Transactional(readOnly = true)
    public Page<BillPaymentResponse> listMine(AuthenticatedUser caller, Pageable pageable) {
        return bills.findByUserId(caller.userId(), pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<BillPaymentResponse> listByGroup(AuthenticatedUser caller,
                                                 UUID groupId,
                                                 Pageable pageable) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new BillPaymentOperationException("Group not found"));
        // For now only the creator sees the group's bills — same access
        // rule that gates who can spend the group wallet. Broader
        // "ACTIVE members can see" could come later, but starting
        // conservative.
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new BillPaymentOperationException("Group not found");
        }
        return bills.findByGroupId(groupId, pageable).map(this::toResponse);
    }

    /**
     * Requery Monnify for the latest vend status. Used when a vend came
     * back {@code IN_PROGRESS} — the caller polls this endpoint until
     * we transition the local row out of {@code PROCESSING}. Idempotent.
     */
    @Transactional
    public BillPaymentResponse requery(AuthenticatedUser caller, UUID billId) {
        BillPayment bp = bills.findById(billId).orElseThrow(() ->
                new BillPaymentOperationException("Bill not found"));
        if (!authorizedFor(caller, bp)) {
            throw new BillPaymentOperationException("Bill not found");
        }
        if (bp.getStatus() != BillPaymentStatus.PROCESSING) {
            return toResponse(bp);  // nothing to requery for
        }
        if (bp.getVendReference() == null) {
            return toResponse(bp);
        }

        VendEnvelope env;
        try {
            env = billsClient.requery(bp.getVendReference());
        } catch (MonnifyApiException e) {
            log.warn("Bill requery failed billId={} status={} body={}", billId, e.getStatus(), e.getResponseBody());
            // Don't unwind — the local row is still legitimately
            // PROCESSING. Just surface the error and let the caller retry.
            throw new BillPaymentOperationException("Requery failed at Monnify.", e);
        }

        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            return toResponse(bp);
        }
        String vs = env.responseBody().vendStatus();
        if ("SUCCESS".equalsIgnoreCase(vs)) {
            bp.setStatus(BillPaymentStatus.COMPLETED);
            bp.setCompletedAt(Instant.now());
            if (bp.getMonnifyReference() == null) {
                bp.setMonnifyReference(env.responseBody().transactionReference());
            }
            if (bp.getDeliveryToken() == null) {
                bp.setDeliveryToken(env.responseBody().description());
            }
            bills.save(bp);
            log.info("BillPayment {} promoted to COMPLETED via requery", billId);
        } else if ("FAILED".equalsIgnoreCase(vs)) {
            bp.setStatus(BillPaymentStatus.FAILED);
            bp.setFailureReason(truncate(env.responseBody().description(), 512));
            bills.save(bp);
            log.warn("BillPayment {} moved to FAILED via requery", billId);
        }
        return toResponse(bp);
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private boolean authorizedFor(AuthenticatedUser caller, BillPayment bp) {
        if (bp.getUser().getId().equals(caller.userId())) return true;
        if (bp.getGroup() != null && bp.getGroup().getCreator().getId().equals(caller.userId())) return true;
        return false;
    }

    private String describeLedgerLine(BillPayment bp) {
        String biller = bp.getBillerCode() == null ? "biller" : bp.getBillerCode();
        String source = bp.getPaymentSource() == BillPaymentSource.GROUP_WALLET
                ? "group wallet"
                : "personal wallet";
        return "Bill payment (" + biller + ") from " + source;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private BillPaymentResponse toResponse(BillPayment bp) {
        return new BillPaymentResponse(
                bp.getId(),
                bp.getUser().getId(),
                bp.getGroup() == null ? null : bp.getGroup().getId(),
                bp.getPaymentSource(),
                bp.getBillerType(),
                bp.getBillerCode(),
                bp.getProductCode(),
                bp.getCustomerReference(),
                bp.getCustomerName(),
                bp.getAmount(),
                bp.getStatus(),
                bp.getMonnifyReference(),
                bp.getVendReference(),
                bp.getDeliveryToken(),
                bp.getValidatedAt(),
                bp.getCompletedAt(),
                bp.getFailureReason(),
                bp.getCreatedAt()
        );
    }
}
