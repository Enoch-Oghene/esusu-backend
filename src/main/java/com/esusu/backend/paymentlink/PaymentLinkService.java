package com.esusu.backend.paymentlink;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyCheckoutClient;
import com.esusu.backend.monnify.MonnifyCheckoutClient.InitTransactionEnvelope;
import com.esusu.backend.paymentlink.dto.CreatePaymentLinkRequest;
import com.esusu.backend.paymentlink.dto.InitiatePayLinkCheckoutRequest;
import com.esusu.backend.paymentlink.dto.PaymentLinkResponse;
import com.esusu.backend.paymentlink.dto.PublicPaymentLinkView;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Group-scoped shareable pay-links.
 *
 * <p><b>Design note.</b> Monnify's documented Payment Links product is
 * dashboard-only; there's no create-link API. This service implements the
 * ajo pay-link feature as an in-house construct layered on the standard
 * Monnify Checkout (Init Transaction) API — the same underlying primitive
 * Monnify's own dashboard Payment Links uses. Multiple payers can share
 * one link; each pay attempt gets its own Monnify paymentReference.
 *
 * <p>The public {@link #initiateCheckoutForPayer} entrypoint is called
 * from a no-auth REST controller, so extra care is taken to leak the
 * minimum amount of information back to the payer.
 */
@Service
@Profile("!test")
public class PaymentLinkService {

    private static final Logger log = LoggerFactory.getLogger(PaymentLinkService.class);

    private static final String LINK_SLUG_PREFIX = "esusu-pl-";
    /** Base62 alphabet for slugs — omits chars that look alike (0/O, 1/l). */
    private static final char[] SLUG_ALPHABET =
            "23456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz".toCharArray();
    private static final int SLUG_BODY_LEN = 8; // ~48 bits — plenty for demo cardinality
    private static final SecureRandom RNG = new SecureRandom();

    /** Namespaces our merchant-side paymentReference on Monnify Checkout inits. */
    private static final String PAY_REF_PREFIX = "esusu-plpay-";

    private final PaymentLinkRepository links;
    private final GroupRepository groups;
    private final UserRepository users;
    private final MonnifyCheckoutClient checkoutClient;
    private final String redirectUrl;

    public PaymentLinkService(PaymentLinkRepository links,
                              GroupRepository groups,
                              UserRepository users,
                              MonnifyCheckoutClient checkoutClient,
                              @Value("${esusu.checkout.redirect-url:https://my-esusuuu.vercel.app/checkout/return}")
                              String redirectUrl) {
        this.links = links;
        this.groups = groups;
        this.users = users;
        this.checkoutClient = checkoutClient;
        this.redirectUrl = redirectUrl;
    }

    // ------------------------------------------------------------------------
    // Admin (authenticated)
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "PAYMENT_LINK_CREATE", entityType = "PaymentLink")
    public PaymentLinkResponse create(AuthenticatedUser caller, UUID groupId, CreatePaymentLinkRequest req) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new PaymentLinkOperationException("Group not found"));
        if (g.getStatus() != GroupStatus.ACTIVE) {
            throw new PaymentLinkOperationException(
                    "Group is not ACTIVE (status=" + g.getStatus() + ")");
        }
        if (!g.getCreator().getId().equals(caller.userId())) {
            // Hide group existence from non-creators.
            throw new PaymentLinkOperationException("Group not found");
        }
        User creator = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        PaymentLink link = new PaymentLink();
        link.setGroup(g);
        link.setCreatedBy(creator);
        link.setPublicSlug(generateUniqueSlug());
        link.setAmount(req.amount());
        link.setDescription(req.description() == null || req.description().isBlank()
                ? "Contribution to " + g.getName()
                : req.description());
        link.setStatus(PaymentLinkStatus.ACTIVE);
        link.setExpiryDate(req.expiryDate());
        links.save(link);
        log.info("PaymentLink created id={} groupId={} slug={} amount={}",
                link.getId(), groupId, link.getPublicSlug(), link.getAmount());
        return toResponse(link);
    }

    @Transactional(readOnly = true)
    public Page<PaymentLinkResponse> listByGroup(AuthenticatedUser caller, UUID groupId, Pageable pageable) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new PaymentLinkOperationException("Group not found"));
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new PaymentLinkOperationException("Group not found");
        }
        return links.findByGroupId(groupId, pageable).map(this::toResponse);
    }

    @Transactional
    @Auditable(action = "PAYMENT_LINK_DEACTIVATE", entityType = "PaymentLink")
    public PaymentLinkResponse deactivate(AuthenticatedUser caller, UUID linkId) {
        PaymentLink link = links.findById(linkId).orElseThrow(() ->
                new PaymentLinkOperationException("Payment link not found"));
        if (!link.getGroup().getCreator().getId().equals(caller.userId())) {
            throw new PaymentLinkOperationException("Payment link not found");
        }
        if (link.getStatus() == PaymentLinkStatus.CANCELLED) {
            return toResponse(link);
        }
        link.setStatus(PaymentLinkStatus.CANCELLED);
        link.setCancelledAt(Instant.now());
        links.save(link);
        log.info("PaymentLink {} deactivated", linkId);
        return toResponse(link);
    }

    // ------------------------------------------------------------------------
    // Public (no auth)
    // ------------------------------------------------------------------------

    /**
     * Fetches the payer-safe view of a link by public slug. Throws
     * {@link PaymentLinkOperationException} with "not found" for any
     * lookup miss so the endpoint can 404 without leaking whether the
     * slug existed.
     */
    @Transactional(readOnly = true)
    public PublicPaymentLinkView getPublicView(String slug) {
        PaymentLink link = links.findByPublicSlug(slug).orElseThrow(() ->
                new PaymentLinkOperationException("Payment link not found"));
        boolean active = link.getStatus() == PaymentLinkStatus.ACTIVE
                && (link.getExpiryDate() == null || link.getExpiryDate().isAfter(Instant.now()));
        return new PublicPaymentLinkView(
                link.getPublicSlug(),
                link.getGroup().getName(),
                link.getAmount(),
                link.getDescription(),
                link.getExpiryDate(),
                active
        );
    }

    /**
     * Public endpoint call: initializes a Monnify Checkout transaction
     * for a payer coming from a shared pay-link and returns the
     * {@code checkoutUrl} they should be redirected to.
     *
     * <p>Called from a no-auth controller. Do not leak internal ids.
     */
    @Transactional
    public String initiateCheckoutForPayer(String slug, InitiatePayLinkCheckoutRequest req) {
        PaymentLink link = links.findByPublicSlug(slug).orElseThrow(() ->
                new PaymentLinkOperationException("Payment link not found"));
        if (link.getStatus() != PaymentLinkStatus.ACTIVE) {
            throw new PaymentLinkOperationException("This payment link is no longer active.");
        }
        if (link.getExpiryDate() != null && link.getExpiryDate().isBefore(Instant.now())) {
            // Auto-transition to EXPIRED so the admin view surfaces the correct state.
            link.setStatus(PaymentLinkStatus.EXPIRED);
            links.save(link);
            throw new PaymentLinkOperationException("This payment link has expired.");
        }

        // Resolve the amount: fixed on the link takes precedence; else
        // require the payer to have supplied one.
        BigDecimal amount = link.getAmount();
        if (amount == null) {
            if (req.amount() == null) {
                throw new PaymentLinkOperationException(
                        "This link accepts payer-chosen amounts — please enter an amount.");
            }
            amount = req.amount();
        }

        // Each pay attempt gets a unique Monnify paymentReference — a
        // pay-link can be paid many times, and we want per-payment ledger
        // traceability.
        String paymentReference = PAY_REF_PREFIX + UUID.randomUUID();
        String description = link.getDescription() == null
                ? "Contribution to " + link.getGroup().getName()
                : link.getDescription();

        InitTransactionEnvelope env;
        try {
            env = checkoutClient.initTransaction(
                    paymentReference,
                    amount,
                    req.customerName(),
                    req.customerEmail(),
                    description,
                    redirectUrl
            );
        } catch (MonnifyApiException e) {
            log.warn("PaymentLink {} Monnify init failed: {}", slug,
                    e.getResponseBody() == null ? e.getMessage() : e.getResponseBody());
            throw new PaymentLinkOperationException(
                    "Couldn't reach the payment provider — please try again shortly.", e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null
                || env.responseBody().checkoutUrl() == null) {
            throw new PaymentLinkOperationException(
                    "Payment provider rejected the request — please try again.");
        }

        log.info("PaymentLink {} initiated Monnify checkout paymentReference={} amount={}",
                slug, paymentReference, amount);
        return env.responseBody().checkoutUrl();
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    /**
     * Generates a Base62 slug with our prefix. Retries on the (very rare)
     * uniqueness collision. Cardinality ~ {@code 55^8 ≈ 4.6 × 10^13} —
     * more than enough headroom for demo + hackathon.
     */
    private String generateUniqueSlug() {
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder sb = new StringBuilder(LINK_SLUG_PREFIX);
            for (int i = 0; i < SLUG_BODY_LEN; i++) {
                sb.append(SLUG_ALPHABET[RNG.nextInt(SLUG_ALPHABET.length)]);
            }
            String candidate = sb.toString();
            if (links.findByPublicSlug(candidate).isEmpty()) {
                return candidate;
            }
        }
        throw new PaymentLinkOperationException("Could not allocate a unique slug — retry.");
    }

    private PaymentLinkResponse toResponse(PaymentLink link) {
        return new PaymentLinkResponse(
                link.getId(),
                link.getGroup().getId(),
                link.getCreatedBy().getId(),
                link.getPublicSlug(),
                link.getAmount(),
                link.getDescription(),
                link.getStatus(),
                link.getExpiryDate(),
                link.getPaymentCount(),
                link.getTotalCollected(),
                link.getCancelledAt(),
                link.getCreatedAt()
        );
    }
}
