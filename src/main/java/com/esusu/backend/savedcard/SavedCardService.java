package com.esusu.backend.savedcard;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyCheckoutClient;
import com.esusu.backend.monnify.MonnifyCheckoutClient.ChargeCardTokenEnvelope;
import com.esusu.backend.savedcard.dto.CreateSavedCardRequest;
import com.esusu.backend.savedcard.dto.SavedCardResponse;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saved-card lifecycle + charge orchestration.
 *
 * <h2>How cards get saved</h2>
 * After a successful CHECKOUT contribution, the frontend receives
 * {@code cardDetails} on Monnify's SDK {@code onComplete} callback.
 * If the payer opted in ("Save this card for one-tap") the frontend
 * POSTs those details here — we never see the PAN.
 *
 * <h2>How cards get charged</h2>
 * The ContributionService's CARD_TOKEN branch calls
 * {@link #chargeForContribution} with the caller's default (or
 * chosen) saved card. Success → contribution marked PAID via the
 * existing {@code markPaid} path (wallet credit + ledger CREDIT +
 * trust event + notification).
 *
 * <h2>Idempotency</h2>
 * Every charge uses {@code esusu-cardpay-{contributionUUID}} as the
 * Monnify {@code paymentReference} — retrying against the same
 * contribution reuses Monnify's original transaction.
 */
@Service
@Profile("!test")
public class SavedCardService {

    private static final Logger log = LoggerFactory.getLogger(SavedCardService.class);
    private static final String PAY_REF_PREFIX = "esusu-cardpay-";

    private final SavedCardRepository cards;
    private final UserRepository users;
    private final MonnifyCheckoutClient checkoutClient;

    public SavedCardService(SavedCardRepository cards,
                            UserRepository users,
                            MonnifyCheckoutClient checkoutClient) {
        this.cards = cards;
        this.users = users;
        this.checkoutClient = checkoutClient;
    }

    // ------------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "CARD_SAVE", entityType = "SavedCard")
    public SavedCardResponse save(AuthenticatedUser caller, CreateSavedCardRequest req) {
        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        // Dedup: if this token already exists for this user, return it
        // (also updates isDefault if the caller asked).
        Optional<SavedCard> existing = cards
                .findByUserIdAndMonnifyCardTokenAndDeletedAtIsNull(u.getId(), req.monnifyCardToken());
        if (existing.isPresent()) {
            SavedCard c = existing.get();
            if (req.setAsDefault() && !c.isDefault()) {
                clearDefault(u.getId());
                c.setDefault(true);
                cards.save(c);
            }
            return toResponse(c);
        }

        // If they want this new card as default, clear any existing default first.
        if (req.setAsDefault() || cards.findActiveByUserId(u.getId()).isEmpty()) {
            clearDefault(u.getId());
        }

        SavedCard c = new SavedCard();
        c.setUser(u);
        c.setMonnifyCardToken(req.monnifyCardToken());
        c.setLast4(req.last4());
        c.setCardType(blankToNull(req.cardType()));
        c.setBankName(blankToNull(req.bankName()));
        c.setHolderName(blankToNull(req.holderName()));
        c.setExpMonth(blankToNull(req.expMonth()));
        c.setExpYear(blankToNull(req.expYear()));
        c.setSourceTransactionReference(blankToNull(req.sourceTransactionReference()));
        // First card auto-defaults; explicit request also honoured.
        c.setDefault(req.setAsDefault() || cards.findDefaultForUser(u.getId()).isEmpty());
        cards.save(c);
        log.info("SavedCard created id={} userId={} last4={} isDefault={}",
                c.getId(), u.getId(), c.getLast4(), c.isDefault());
        return toResponse(c);
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<SavedCardResponse> listMine(AuthenticatedUser caller) {
        return cards.findActiveByUserId(caller.userId()).stream()
                .map(this::toResponse).toList();
    }

    /** For ContributionService — the caller's default card, if any. */
    @Transactional(readOnly = true)
    public Optional<SavedCard> findDefaultFor(UUID userId) {
        return cards.findDefaultForUser(userId);
    }

    @Transactional(readOnly = true)
    public Optional<SavedCard> findByIdForCaller(AuthenticatedUser caller, UUID cardId) {
        return cards.findById(cardId)
                .filter(c -> c.getDeletedAt() == null
                        && c.getUser().getId().equals(caller.userId()));
    }

    // ------------------------------------------------------------------------
    // Set default / delete
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "CARD_SET_DEFAULT", entityType = "SavedCard")
    public SavedCardResponse setDefault(AuthenticatedUser caller, UUID cardId) {
        SavedCard c = cards.findById(cardId).orElseThrow(() ->
                new SavedCardOperationException("Saved card not found"));
        if (!c.getUser().getId().equals(caller.userId()) || c.getDeletedAt() != null) {
            throw new SavedCardOperationException("Saved card not found");
        }
        if (c.isDefault()) return toResponse(c);
        clearDefault(caller.userId());
        c.setDefault(true);
        cards.save(c);
        return toResponse(c);
    }

    @Transactional
    @Auditable(action = "CARD_DELETE", entityType = "SavedCard")
    public void delete(AuthenticatedUser caller, UUID cardId) {
        SavedCard c = cards.findById(cardId).orElseThrow(() ->
                new SavedCardOperationException("Saved card not found"));
        if (!c.getUser().getId().equals(caller.userId()) || c.getDeletedAt() != null) {
            throw new SavedCardOperationException("Saved card not found");
        }
        c.setDeletedAt(Instant.now());
        c.setDefault(false);
        cards.save(c);
        log.info("SavedCard {} soft-deleted", cardId);
    }

    // ------------------------------------------------------------------------
    // Charge (ContributionService integration)
    // ------------------------------------------------------------------------

    /**
     * Charges the caller's default (or a specifically-chosen) saved card
     * for a contribution. Uses the contribution UUID as the payment
     * reference stem so retries reuse the same Monnify transaction.
     *
     * @param payer         the contribution payer
     * @param cardId        optional; if null, uses the payer's default card
     * @param contributionId the contribution being funded
     * @param amount         NGN
     * @param groupName      shown as the payment description
     * @return the resulting Monnify transaction reference (for saving on the contribution)
     */
    @Transactional
    public ChargeResult chargeForContribution(User payer,
                                              UUID cardId,
                                              UUID contributionId,
                                              BigDecimal amount,
                                              String groupName) {
        SavedCard card;
        if (cardId != null) {
            card = cards.findById(cardId)
                    .filter(c -> c.getDeletedAt() == null
                            && c.getUser().getId().equals(payer.getId()))
                    .orElseThrow(() -> new SavedCardOperationException("Saved card not found"));
        } else {
            card = cards.findDefaultForUser(payer.getId()).orElseThrow(() ->
                    new SavedCardOperationException(
                            "No saved card on file — the member must save a card first."));
        }

        String paymentReference = PAY_REF_PREFIX + contributionId;
        String email = payer.getEmail() != null
                ? payer.getEmail()
                : "member-" + payer.getId().toString().substring(0, 8) + "@esusu.test";
        String name = card.getHolderName() != null
                ? card.getHolderName()
                : "Esusu Member";

        ChargeCardTokenEnvelope env;
        try {
            env = checkoutClient.chargeCardToken(
                    paymentReference,
                    card.getMonnifyCardToken(),
                    amount,
                    name,
                    email,
                    "Esusu contribution to " + groupName
            );
        } catch (MonnifyApiException e) {
            throw new SavedCardOperationException(
                    "Card charge failed at Monnify: "
                            + (e.getResponseBody() == null ? e.getMessage() : e.getResponseBody()), e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            throw new SavedCardOperationException(
                    "Card charge rejected: " + (env == null ? "no response" : env.responseMessage()));
        }
        String status = env.responseBody().paymentStatus();
        if ("OTP_AUTHORIZATION_REQUIRED".equalsIgnoreCase(status)) {
            // Rare — Monnify occasionally challenges even a tokenized card.
            // We surface a specific message so the caller can prompt the
            // member to fall back to full checkout.
            throw new SavedCardOperationException(
                    "Card issuer requires OTP authorization. Use full checkout for this payment.");
        }
        if (!"PAID".equalsIgnoreCase(status)) {
            throw new SavedCardOperationException(
                    "Card charge did not complete (status=" + status + ")");
        }

        log.info("Card charged for contribution {} paymentReference={} txnRef={}",
                contributionId, paymentReference, env.responseBody().transactionReference());
        return new ChargeResult(
                env.responseBody().transactionReference(),
                env.responseBody().paymentReference(),
                env.responseBody().amountPaid()
        );
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private void clearDefault(UUID userId) {
        cards.findDefaultForUser(userId).ifPresent(existing -> {
            existing.setDefault(false);
            cards.save(existing);
        });
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private SavedCardResponse toResponse(SavedCard c) {
        return new SavedCardResponse(
                c.getId(),
                c.getUser().getId(),
                c.getLast4(),
                c.getCardType(),
                c.getBankName(),
                c.getHolderName(),
                c.getExpMonth(),
                c.getExpYear(),
                c.isDefault(),
                c.getCreatedAt()
        );
    }

    /** Return of a successful Monnify token charge — enough for the contribution to close out. */
    public record ChargeResult(String monnifyTransactionReference,
                               String paymentReference,
                               BigDecimal amountPaid) {
    }
}
