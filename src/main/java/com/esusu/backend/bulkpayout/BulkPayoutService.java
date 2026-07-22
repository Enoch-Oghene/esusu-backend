package com.esusu.backend.bulkpayout;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.bulkpayout.dto.BulkPayoutResponse;
import com.esusu.backend.bulkpayout.dto.CreateBulkPayoutRequest;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.ledger.LedgerService;
import com.esusu.backend.ledger.LedgerSourceType;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyDisbursementClient;
import com.esusu.backend.monnify.MonnifyDisbursementClient.BulkItem;
import com.esusu.backend.monnify.MonnifyDisbursementClient.BulkTransferEnvelope;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.esusu.backend.wallet.Wallet;
import com.esusu.backend.wallet.WalletService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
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
 * Group-scoped bulk payouts. Only the group creator can initiate.
 *
 * <h2>Money movement</h2>
 * On successful Monnify {@code initiate}:
 *  1. Debit the group wallet by the total amount
 *  2. Write a single PAYOUT ledger entry (batch-level) keyed by the
 *     batch reference — item-level entries would clutter the ledger
 *     and the batch reference is enough to correlate downstream.
 *  3. Persist the BulkPayout + its BulkPayoutItem rows
 * All three happen in the same {@code @Transactional} — if Monnify
 * rejects the whole batch, everything rolls back.
 *
 * <p>Partial success (Monnify's default {@code onValidationFailure=CONTINUE}
 * means individual items can fail even when the batch is accepted) is
 * captured on the item rows — the batch-level wallet debit still
 * covers the full submitted total; a follow-up phase can reconcile
 * item failures and credit refunds back into the wallet.
 */
@Service
@Profile("!test")
public class BulkPayoutService {

    private static final Logger log = LoggerFactory.getLogger(BulkPayoutService.class);

    private static final String BATCH_REF_PREFIX = "esusu-bulk-";
    private static final String ITEM_REF_PREFIX  = "esusu-bulkitem-";

    private final BulkPayoutRepository bulkPayouts;
    private final GroupRepository groups;
    private final UserRepository users;
    private final MonnifyDisbursementClient client;
    /**
     * Merchant disbursement wallet number. Sourced from
     * {@code ESUSU_DISBURSEMENT_ACCOUNT_NUMBER} env var (see also the
     * matching var used by the single-transfer flow when wired). A
     * blank value here fails the batch pre-Monnify so we surface a
     * clear message rather than a cryptic Monnify 400.
     */
    private final String sourceAccountNumber;
    private final WalletService walletService;
    private final LedgerService ledgerService;

    public BulkPayoutService(BulkPayoutRepository bulkPayouts,
                             GroupRepository groups,
                             UserRepository users,
                             MonnifyDisbursementClient client,
                             @org.springframework.beans.factory.annotation.Value("${esusu.monnify.disbursement-account-number:}")
                             String sourceAccountNumber,
                             WalletService walletService,
                             LedgerService ledgerService) {
        this.bulkPayouts = bulkPayouts;
        this.groups = groups;
        this.users = users;
        this.client = client;
        this.sourceAccountNumber = sourceAccountNumber;
        this.walletService = walletService;
        this.ledgerService = ledgerService;
    }

    // ------------------------------------------------------------------------
    // Initiate
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "BULK_PAYOUT_INITIATE", entityType = "BulkPayout")
    public BulkPayoutResponse initiate(AuthenticatedUser caller, UUID groupId, CreateBulkPayoutRequest req) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new BulkPayoutOperationException("Group not found"));
        if (g.getStatus() != GroupStatus.ACTIVE) {
            throw new BulkPayoutOperationException(
                    "Group is not ACTIVE (status=" + g.getStatus() + ")");
        }
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new BulkPayoutOperationException("Group not found");
        }
        if (sourceAccountNumber == null || sourceAccountNumber.isBlank()) {
            throw new BulkPayoutOperationException(
                    "Disbursement source account not configured. "
                            + "Set ESUSU_DISBURSEMENT_ACCOUNT_NUMBER to the merchant wallet on Monnify.");
        }
        User initiator = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        BigDecimal total = req.items().stream()
                .map(CreateBulkPayoutRequest.Item::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Wallet groupWallet = walletService.ensureFor(g);
        if (groupWallet.getBalance().compareTo(total) < 0) {
            throw new BulkPayoutOperationException(
                    "Group wallet balance (" + groupWallet.getBalance()
                            + ") is less than the batch total (" + total + ")");
        }

        BulkPayout batch = new BulkPayout();
        batch.setGroup(g);
        batch.setInitiatedBy(initiator);
        batch.setBatchReference(BATCH_REF_PREFIX + UUID.randomUUID());
        batch.setTitle(req.title());
        batch.setNarration(req.narration() == null || req.narration().isBlank()
                ? "Esusu group payout"
                : req.narration());
        batch.setSourceAccountNumber(sourceAccountNumber);
        batch.setTotalAmount(total);
        batch.setStatus(BulkPayoutStatus.PENDING);

        List<BulkItem> monnifyItems = new ArrayList<>(req.items().size());
        for (CreateBulkPayoutRequest.Item row : req.items()) {
            BulkPayoutItem item = new BulkPayoutItem();
            item.setRecipientUserId(row.recipientUserId());
            item.setItemReference(ITEM_REF_PREFIX + UUID.randomUUID());
            item.setAmount(row.amount());
            item.setNarration(row.narration() == null || row.narration().isBlank()
                    ? batch.getNarration()
                    : row.narration());
            item.setDestinationAccountNumber(row.destinationAccountNumber());
            item.setDestinationBankCode(row.destinationBankCode());
            item.setStatus(BulkPayoutItemStatus.PENDING);
            batch.addItem(item);

            monnifyItems.add(new BulkItem(
                    item.getAmount(),
                    item.getItemReference(),
                    item.getNarration(),
                    item.getDestinationBankCode(),
                    item.getDestinationAccountNumber()
            ));
        }
        bulkPayouts.save(batch);

        BulkTransferEnvelope env;
        try {
            env = client.bulkTransfer(
                    batch.getBatchReference(),
                    batch.getTitle(),
                    batch.getNarration(),
                    batch.getSourceAccountNumber(),
                    monnifyItems,
                    "CONTINUE",
                    25
            );
        } catch (MonnifyApiException e) {
            batch.setStatus(BulkPayoutStatus.FAILED);
            batch.setFailureReason(truncate(
                    e.getResponseBody() == null ? e.getMessage() : e.getResponseBody(), 512));
            bulkPayouts.save(batch);
            throw new BulkPayoutOperationException(
                    "Bulk transfer failed at Monnify: "
                            + (e.getResponseBody() == null ? e.getMessage() : e.getResponseBody()), e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            batch.setStatus(BulkPayoutStatus.FAILED);
            batch.setFailureReason(env == null ? "no response" : env.responseMessage());
            bulkPayouts.save(batch);
            throw new BulkPayoutOperationException(
                    "Bulk transfer rejected: "
                            + (env == null ? "no response" : env.responseMessage()));
        }

        applyMonnifyBody(batch, env.responseBody());

        // Debit + ledger — one batch-level PAYOUT entry keyed by our batch
        // reference so downstream reconciliation can join items back.
        walletService.debit(groupWallet, batch.getTotalAmount());
        ledgerService.recordDebit(
                LedgerSourceType.PAYOUT,
                batch.getId(),
                batch.getTotalAmount(),
                "Bulk payout · " + batch.getItems().size() + " recipients · " + batch.getTitle(),
                batch.getBatchReference()
        );

        bulkPayouts.save(batch);
        log.info("BulkPayout initiated id={} groupId={} items={} total={} status={}",
                batch.getId(), groupId, batch.getItems().size(), batch.getTotalAmount(), batch.getStatus());
        return toResponse(batch);
    }

    // ------------------------------------------------------------------------
    // Refresh
    // ------------------------------------------------------------------------

    @Transactional
    public BulkPayoutResponse refreshStatus(AuthenticatedUser caller, UUID bulkPayoutId) {
        BulkPayout batch = loadForCaller(caller, bulkPayoutId);
        if (batch.getStatus() == BulkPayoutStatus.COMPLETED
                || batch.getStatus() == BulkPayoutStatus.FAILED
                || batch.getStatus() == BulkPayoutStatus.PARTIAL) {
            return toResponse(batch);
        }
        BulkTransferEnvelope env;
        try {
            env = client.bulkSummary(batch.getBatchReference());
        } catch (MonnifyApiException e) {
            throw new BulkPayoutOperationException("Bulk summary lookup failed at Monnify.", e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            return toResponse(batch);
        }
        applyMonnifyBody(batch, env.responseBody());
        bulkPayouts.save(batch);
        return toResponse(batch);
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public BulkPayoutResponse getById(AuthenticatedUser caller, UUID bulkPayoutId) {
        return toResponse(loadForCaller(caller, bulkPayoutId));
    }

    @Transactional(readOnly = true)
    public Page<BulkPayoutResponse> listByGroup(AuthenticatedUser caller, UUID groupId, Pageable pageable) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new BulkPayoutOperationException("Group not found"));
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new BulkPayoutOperationException("Group not found");
        }
        return bulkPayouts.findByGroupId(groupId, pageable).map(this::toResponse);
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private BulkPayout loadForCaller(AuthenticatedUser caller, UUID bulkPayoutId) {
        BulkPayout b = bulkPayouts.findById(bulkPayoutId).orElseThrow(() ->
                new BulkPayoutOperationException("Bulk payout not found"));
        boolean authorised = b.getGroup().getCreator().getId().equals(caller.userId())
                || b.getInitiatedBy().getId().equals(caller.userId());
        if (!authorised) {
            throw new BulkPayoutOperationException("Bulk payout not found");
        }
        return b;
    }

    private void applyMonnifyBody(BulkPayout batch, MonnifyDisbursementClient.BulkTransferEnvelope.BulkTransferBody body) {
        if (body.batchStatus() != null) {
            batch.setMonnifyBatchStatus(body.batchStatus());
            batch.setStatus(mapBatchStatus(body));
        }
        if (body.totalTxns() != null) batch.setTotalTxns(body.totalTxns());
        if (body.successfulTxns() != null) batch.setSuccessfulTxns(body.successfulTxns());
        if (body.failedTxns() != null) batch.setFailedTxns(body.failedTxns());
    }

    /**
     * Maps Monnify's batch status onto ours, with a PARTIAL bucket for
     * the case where some items succeeded and some failed.
     */
    private static BulkPayoutStatus mapBatchStatus(MonnifyDisbursementClient.BulkTransferEnvelope.BulkTransferBody body) {
        String raw = body.batchStatus();
        if (raw == null) return BulkPayoutStatus.PENDING;
        String norm = raw.replace(' ', '_').toUpperCase(Locale.ENGLISH);
        BulkPayoutStatus mapped = switch (norm) {
            case "PENDING", "PENDING_AUTHORIZATION" -> BulkPayoutStatus.PENDING;
            case "IN_PROGRESS", "PROCESSING" -> BulkPayoutStatus.IN_PROGRESS;
            case "COMPLETED", "SUCCESS", "SUCCESSFUL" -> BulkPayoutStatus.COMPLETED;
            case "FAILED" -> BulkPayoutStatus.FAILED;
            default -> {
                log.warn("Unknown batch status from Monnify: {} — treating as IN_PROGRESS", raw);
                yield BulkPayoutStatus.IN_PROGRESS;
            }
        };
        // Downgrade COMPLETED to PARTIAL if item-level counts say some failed.
        if (mapped == BulkPayoutStatus.COMPLETED
                && body.failedTxns() != null && body.failedTxns() > 0
                && body.successfulTxns() != null && body.successfulTxns() > 0) {
            return BulkPayoutStatus.PARTIAL;
        }
        return mapped;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private BulkPayoutResponse toResponse(BulkPayout b) {
        List<BulkPayoutResponse.Item> items = new ArrayList<>(b.getItems().size());
        for (BulkPayoutItem it : b.getItems()) {
            items.add(new BulkPayoutResponse.Item(
                    it.getId(),
                    it.getRecipientUserId(),
                    it.getItemReference(),
                    it.getAmount(),
                    it.getNarration(),
                    it.getDestinationAccountNumber(),
                    it.getDestinationBankCode(),
                    it.getStatus(),
                    it.getFailureReason()
            ));
        }
        return new BulkPayoutResponse(
                b.getId(),
                b.getGroup().getId(),
                b.getInitiatedBy().getId(),
                b.getBatchReference(),
                b.getTitle(),
                b.getNarration(),
                b.getTotalAmount(),
                b.getStatus(),
                b.getMonnifyBatchStatus(),
                b.getTotalTxns(),
                b.getSuccessfulTxns(),
                b.getFailedTxns(),
                b.getCompletedAt(),
                b.getFailureReason(),
                b.getCreatedAt(),
                items
        );
    }
}
