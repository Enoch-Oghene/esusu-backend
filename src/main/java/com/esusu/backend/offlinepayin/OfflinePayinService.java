package com.esusu.backend.offlinepayin;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupMembership;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.offlinepayin.dto.IssueOfflinePayinTokenRequest;
import com.esusu.backend.offlinepayin.dto.OfflinePaymentTokenResponse;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cash-payment token lifecycle for Monnify Offline Pay-ins.
 *
 * <p>Product codes themselves live on Monnify's dashboard (Offline
 * Products are created there, not via API). We reference the merchant's
 * primary offline product via {@code ESUSU_MONNIFY_OFFLINE_PRODUCT_CODE}
 * and stamp it on every token at issue time — that snapshot means a
 * dashboard-side reconfigure doesn't invalidate historical tokens.
 *
 * <p>The {@code PayerVerificationController} calls
 * {@link #resolveForVerification} synchronously from the public
 * Monnify callback endpoint. The webhook handler (in the webhook
 * module) calls {@link #markConsumedByAgent} when a
 * {@code SUCCESSFUL_TRANSACTION} lands with
 * {@code product.type = OFFLINE_PAYMENT_AGENT}.
 */
@Service
@Profile("!test")
public class OfflinePayinService {

    private static final Logger log = LoggerFactory.getLogger(OfflinePayinService.class);

    /** Alphabet used for recipient IDs — uppercase, no ambiguous 0/O/1/I. */
    private static final char[] RECIPIENT_ALPHABET =
            "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final int RECIPIENT_ID_LEN = 10;
    private static final SecureRandom RNG = new SecureRandom();

    private final OfflinePaymentTokenRepository tokens;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final UserRepository users;

    /** Monnify Offline Product code — configured on the dashboard, referenced here. */
    private final String monnifyProductCode;

    public OfflinePayinService(OfflinePaymentTokenRepository tokens,
                               GroupRepository groups,
                               GroupMembershipRepository memberships,
                               UserRepository users,
                               @Value("${esusu.monnify.offline-product-code:}")
                               String monnifyProductCode) {
        this.tokens = tokens;
        this.groups = groups;
        this.memberships = memberships;
        this.users = users;
        this.monnifyProductCode = monnifyProductCode;
    }

    // ------------------------------------------------------------------------
    // Issue
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "OFFLINE_TOKEN_ISSUE", entityType = "OfflinePaymentToken")
    public OfflinePaymentTokenResponse issue(AuthenticatedUser caller, IssueOfflinePayinTokenRequest req) {
        if (monnifyProductCode == null || monnifyProductCode.isBlank()) {
            throw new OfflinePayinOperationException(
                    "Offline Products not configured. "
                            + "Set ESUSU_MONNIFY_OFFLINE_PRODUCT_CODE to the merchant's Monnify Offline Product code.");
        }
        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        Group group = null;
        if (req.groupId() != null) {
            group = groups.findById(req.groupId()).orElseThrow(() ->
                    new OfflinePayinOperationException("Group not found"));
            // Payer must be a member of the group.
            GroupMembership membership = memberships
                    .findByGroupIdAndUserId(req.groupId(), u.getId())
                    .orElseThrow(() -> new OfflinePayinOperationException(
                            "You must be a member of the group to generate a cash-payment token for it"));
            if (membership.getStatus() != MembershipStatus.ACTIVE) {
                throw new OfflinePayinOperationException(
                        "Group membership is not ACTIVE (status=" + membership.getStatus() + ")");
            }
        }

        OfflinePaymentToken t = new OfflinePaymentToken();
        t.setUser(u);
        t.setGroup(group);
        t.setMonnifyProductCode(monnifyProductCode);
        t.setPaymentRecipientId(generateUniqueRecipientId());
        t.setPaymentRecipientDescription(buildDescription(u, group, req.description()));
        t.setAmount(req.amount());
        t.setStatus(OfflinePaymentTokenStatus.PENDING);
        t.setReusable(req.reusable());
        t.setExpiryDate(req.expiryDate());
        tokens.save(t);
        log.info("OfflinePayinToken issued id={} userId={} groupId={} recipientId={} reusable={}",
                t.getId(), u.getId(), group != null ? group.getId() : null,
                t.getPaymentRecipientId(), t.isReusable());
        return toResponse(t);
    }

    // ------------------------------------------------------------------------
    // Cancel
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "OFFLINE_TOKEN_CANCEL", entityType = "OfflinePaymentToken")
    public OfflinePaymentTokenResponse cancel(AuthenticatedUser caller, UUID tokenId) {
        OfflinePaymentToken t = tokens.findById(tokenId).orElseThrow(() ->
                new OfflinePayinOperationException("Cash-payment token not found"));
        if (!t.getUser().getId().equals(caller.userId())) {
            throw new OfflinePayinOperationException("Cash-payment token not found");
        }
        if (t.getStatus() == OfflinePaymentTokenStatus.CONSUMED) {
            throw new OfflinePayinOperationException("Cannot cancel a consumed token");
        }
        if (t.getStatus() == OfflinePaymentTokenStatus.CANCELLED) {
            return toResponse(t);
        }
        t.setStatus(OfflinePaymentTokenStatus.CANCELLED);
        tokens.save(t);
        return toResponse(t);
    }

    // ------------------------------------------------------------------------
    // Reads (caller-scoped)
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<OfflinePaymentTokenResponse> listMine(AuthenticatedUser caller) {
        return tokens.findByUserIdOrderByCreatedAtDesc(caller.userId())
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public OfflinePaymentTokenResponse getById(AuthenticatedUser caller, UUID tokenId) {
        OfflinePaymentToken t = tokens.findById(tokenId).orElseThrow(() ->
                new OfflinePayinOperationException("Cash-payment token not found"));
        if (!t.getUser().getId().equals(caller.userId())) {
            throw new OfflinePayinOperationException("Cash-payment token not found");
        }
        return toResponse(t);
    }

    // ------------------------------------------------------------------------
    // Payer Verification (called from the public callback controller)
    // ------------------------------------------------------------------------

    /**
     * Called from {@code PayerVerificationController}. Returns the
     * verification decision Monnify's agent terminal needs. NEVER
     * throws to the caller — a bad lookup returns {@code Optional.empty()}
     * so the controller can respond with Monnify's "unknown recipient"
     * response code rather than a 4xx.
     */
    @Transactional(readOnly = true)
    public Optional<OfflinePaymentToken> resolveForVerification(String productCode, String recipientId) {
        if (productCode == null || recipientId == null) return Optional.empty();
        return tokens.findByMonnifyProductCodeAndPaymentRecipientId(productCode, recipientId);
    }

    /**
     * Called from the {@code SuccessfulTransactionHandler} when the
     * incoming webhook carries {@code product.type = OFFLINE_PAYMENT_AGENT}
     * — flips the token to CONSUMED and records the Monnify txn ref for
     * audit. Idempotent: a repeat delivery for a token already CONSUMED
     * is a no-op.
     */
    @Transactional
    public Optional<OfflinePaymentToken> markConsumedByAgent(String productCode,
                                                             String recipientId,
                                                             String monnifyTxnReference) {
        Optional<OfflinePaymentToken> maybe = tokens.findByMonnifyProductCodeAndPaymentRecipientId(
                productCode, recipientId);
        if (maybe.isEmpty()) return Optional.empty();
        OfflinePaymentToken t = maybe.get();
        if (t.getStatus() == OfflinePaymentTokenStatus.CONSUMED && !t.isReusable()) {
            log.debug("Token {} already CONSUMED — ignoring duplicate webhook", t.getId());
            return maybe;
        }
        t.setStatus(OfflinePaymentTokenStatus.CONSUMED);
        t.setConsumedAt(Instant.now());
        t.setConsumedTxnReference(monnifyTxnReference);
        tokens.save(t);
        log.info("OfflinePayinToken {} CONSUMED via agent txn {}", t.getId(), monnifyTxnReference);
        return maybe;
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private String generateUniqueRecipientId() {
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder sb = new StringBuilder(RECIPIENT_ID_LEN);
            for (int i = 0; i < RECIPIENT_ID_LEN; i++) {
                sb.append(RECIPIENT_ALPHABET[RNG.nextInt(RECIPIENT_ALPHABET.length)]);
            }
            String candidate = sb.toString();
            if (tokens.findByMonnifyProductCodeAndPaymentRecipientId(monnifyProductCode, candidate).isEmpty()) {
                return candidate;
            }
        }
        throw new OfflinePayinOperationException("Could not allocate a unique recipient ID — retry.");
    }

    private static String buildDescription(User u, Group group, String custom) {
        if (custom != null && !custom.isBlank()) {
            return custom.length() > 200 ? custom.substring(0, 200) : custom;
        }
        String userPart = u.getEmail() != null
                ? u.getEmail()
                : "Member " + u.getId().toString().substring(0, 8);
        if (group != null) {
            String grp = group.getName() == null ? "Esusu group" : group.getName();
            return truncate(userPart + " — " + grp, 200);
        }
        return truncate(userPart + " — Esusu top-up", 200);
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private OfflinePaymentTokenResponse toResponse(OfflinePaymentToken t) {
        return new OfflinePaymentTokenResponse(
                t.getId(),
                t.getUser().getId(),
                t.getGroup() != null ? t.getGroup().getId() : null,
                t.getMonnifyProductCode(),
                t.getPaymentRecipientId(),
                t.getPaymentRecipientDescription(),
                t.getAmount(),
                t.getStatus(),
                t.isReusable(),
                t.getExpiryDate(),
                t.getConsumedAt(),
                t.getConsumedTxnReference(),
                t.getCreatedAt()
        );
    }
}
