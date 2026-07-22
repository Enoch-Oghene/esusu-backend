package com.esusu.backend.mandate;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.mandate.dto.CreateMandateRequest;
import com.esusu.backend.mandate.dto.DebitMandateRequest;
import com.esusu.backend.mandate.dto.DirectDebitMandateResponse;
import com.esusu.backend.mandate.dto.MandateDebitResponse;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyDirectDebitClient;
import com.esusu.backend.monnify.MonnifyDirectDebitClient.CancelMandateEnvelope;
import com.esusu.backend.monnify.MonnifyDirectDebitClient.CreateMandateEnvelope;
import com.esusu.backend.monnify.MonnifyDirectDebitClient.DebitMandateEnvelope;
import com.esusu.backend.monnify.MonnifyDirectDebitClient.GetMandatesEnvelope;
import com.esusu.backend.monnify.MonnifyDirectDebitClient.MandateBody;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Direct Debit mandate lifecycle + debit invocation.
 *
 * <h2>Mandate lifecycle</h2>
 * <pre>
 *   create()             → PENDING or PENDING_AUTHORIZATION (row + Monnify)
 *   refreshStatus()      → PENDING_ACTIVATION → ACTIVATED (customer authorized)
 *   cancel()             → CANCELLED (irreversible)
 * </pre>
 *
 * <h2>Debit</h2>
 * A separate row in {@code direct_debit_mandate_debits} is written for
 * every debit call. Idempotent via {@code paymentReference} — a retry
 * on the same reference returns the original row without a second
 * Monnify call.
 *
 * <p>{@link #debitForContribution} is the ajo-embedded call — the
 * ContributionService invokes it when a member submits a
 * {@code paymentMethod = DIRECT_DEBIT} contribution. It reuses the
 * contribution's UUID as the payment reference stem so a
 * contribution retry naturally reuses the same debit.
 */
@Service
@Profile("!test")
public class DirectDebitMandateService {

    private static final Logger log = LoggerFactory.getLogger(DirectDebitMandateService.class);

    /** Namespaces our merchant_reference values so Monnify sees a stable esusu prefix. */
    private static final String MANDATE_REF_PREFIX = "esusu-mandate-";
    /** Namespaces debit payment_reference values. */
    private static final String DEBIT_REF_PREFIX   = "esusu-mandate-debit-";

    private final DirectDebitMandateRepository mandates;
    private final MandateDebitRepository debits;
    private final UserRepository users;
    private final MonnifyDirectDebitClient client;

    public DirectDebitMandateService(DirectDebitMandateRepository mandates,
                                     MandateDebitRepository debits,
                                     UserRepository users,
                                     MonnifyDirectDebitClient client) {
        this.mandates = mandates;
        this.debits = debits;
        this.users = users;
        this.client = client;
    }

    // ------------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------------

    /**
     * Creates a mandate for the caller. If they already have a
     * {@code PENDING_AUTHORIZATION} or {@code ACTIVATED} mandate against
     * the same account, returns that existing row instead of stacking
     * duplicates — the customer should cancel first, then create anew.
     */
    @Transactional
    @Auditable(action = "MANDATE_CREATE", entityType = "DirectDebitMandate")
    public DirectDebitMandateResponse create(AuthenticatedUser caller, CreateMandateRequest req) {
        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        // Refuse to stack — return the existing active/pending mandate.
        Optional<DirectDebitMandate> existing =
                mandates.findFirstByUserIdAndStatus(u.getId(), MandateStatus.ACTIVATED);
        if (existing.isPresent()) {
            log.info("User {} already has ACTIVATED mandate {} — reusing", u.getId(), existing.get().getId());
            return toResponse(existing.get());
        }
        Optional<DirectDebitMandate> pending =
                mandates.findFirstByUserIdAndStatus(u.getId(), MandateStatus.PENDING_AUTHORIZATION);
        if (pending.isPresent()) {
            log.info("User {} already has PENDING_AUTHORIZATION mandate {} — reusing (authorization link still valid)",
                    u.getId(), pending.get().getId());
            return toResponse(pending.get());
        }

        DirectDebitMandate m = new DirectDebitMandate();
        m.setUser(u);
        m.setMerchantReference(MANDATE_REF_PREFIX + UUID.randomUUID());
        m.setStatus(MandateStatus.PENDING);
        m.setMandateAmount(req.mandateAmount());
        m.setDescription(req.description() == null || req.description().isBlank()
                ? "Esusu recurring contribution"
                : req.description());
        m.setPayerAccountNumber(req.payerAccountNumber());
        m.setPayerAccountBankCode(req.payerAccountBankCode());
        mandates.save(m);

        String synthName = "Esusu Member " + u.getId().toString().substring(0, 8);
        String synthEmail = u.getEmail() != null ? u.getEmail()
                : "member-" + u.getId().toString().substring(0, 8) + "@esusu.test";
        String phone = u.getPhone() == null ? "" : u.getPhone().replaceFirst("^\\+", "");

        CreateMandateEnvelope env;
        try {
            env = client.create(
                    m.getMerchantReference(),
                    m.getMandateAmount(),
                    m.getDescription(),
                    synthName,
                    synthEmail,
                    phone,
                    m.getPayerAccountNumber(),
                    m.getPayerAccountBankCode()
            );
        } catch (MonnifyApiException e) {
            m.setStatus(MandateStatus.FAILED);
            m.setFailureReason(truncate(e.getResponseBody() == null ? e.getMessage() : e.getResponseBody(), 512));
            mandates.save(m);
            throw new MandateOperationException(
                    "Mandate creation failed at Monnify: " + (e.getResponseBody() == null ? e.getMessage() : e.getResponseBody()), e);
        }

        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            m.setStatus(MandateStatus.FAILED);
            m.setFailureReason(env == null ? "no response" : env.responseMessage());
            mandates.save(m);
            throw new MandateOperationException(
                    "Mandate creation rejected: " + (env == null ? "no response" : env.responseMessage()));
        }

        applyMonnifyBody(m, env.responseBody());
        mandates.save(m);
        log.info("Mandate created id={} monnifyCode={} status={}",
                m.getId(), m.getMonnifyMandateCode(), m.getStatus());
        return toResponse(m);
    }

    // ------------------------------------------------------------------------
    // Refresh status
    // ------------------------------------------------------------------------

    /**
     * Polls Monnify for the latest status of one of our mandates and
     * updates the local row. Called after the customer has (presumably)
     * clicked the authorization link to see if the mandate is now
     * {@code ACTIVATED}.
     */
    @Transactional
    public DirectDebitMandateResponse refreshStatus(AuthenticatedUser caller, UUID mandateId) {
        DirectDebitMandate m = mandates.findById(mandateId).orElseThrow(() ->
                new MandateOperationException("Mandate not found"));
        if (!m.getUser().getId().equals(caller.userId())) {
            throw new MandateOperationException("Mandate not found");
        }

        // Terminal states don't need a Monnify round-trip.
        switch (m.getStatus()) {
            case CANCELLED, EXPIRED, FAILED, AUTHORIZATION_EXPIRED -> {
                return toResponse(m);
            }
            default -> { /* fall through */ }
        }

        GetMandatesEnvelope env;
        try {
            env = client.status(m.getMerchantReference());
        } catch (MonnifyApiException e) {
            throw new MandateOperationException("Mandate status refresh failed at Monnify.", e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null || env.responseBody().isEmpty()) {
            // Don't demote the local status — just surface a soft "no update".
            return toResponse(m);
        }

        MandateBody body = env.responseBody().get(0);
        applyMonnifyBody(m, body);
        mandates.save(m);
        return toResponse(m);
    }

    // ------------------------------------------------------------------------
    // Cancel
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "MANDATE_CANCEL", entityType = "DirectDebitMandate")
    public DirectDebitMandateResponse cancel(AuthenticatedUser caller, UUID mandateId) {
        DirectDebitMandate m = mandates.findById(mandateId).orElseThrow(() ->
                new MandateOperationException("Mandate not found"));
        if (!m.getUser().getId().equals(caller.userId())) {
            throw new MandateOperationException("Mandate not found");
        }
        if (m.getStatus() == MandateStatus.CANCELLED) {
            return toResponse(m);
        }

        if (m.getMonnifyMandateCode() != null) {
            try {
                CancelMandateEnvelope env = client.cancel(m.getMonnifyMandateCode());
                if (env == null || !env.requestSuccessful()) {
                    throw new MandateOperationException(
                            "Cancel rejected by Monnify: " + (env == null ? "no response" : env.responseMessage()));
                }
            } catch (MonnifyApiException e) {
                throw new MandateOperationException("Mandate cancel failed at Monnify.", e);
            }
        }
        m.setStatus(MandateStatus.CANCELLED);
        m.setCancelledAt(Instant.now());
        mandates.save(m);
        log.info("Mandate {} CANCELLED", mandateId);
        return toResponse(m);
    }

    // ------------------------------------------------------------------------
    // Debit
    // ------------------------------------------------------------------------

    /**
     * Manual debit against the caller's own {@code ACTIVATED} mandate.
     * Returns the persisted {@link MandateDebit} row.
     */
    @Transactional
    @Auditable(action = "MANDATE_DEBIT", entityType = "DirectDebitMandate")
    public MandateDebitResponse debit(AuthenticatedUser caller, UUID mandateId, DebitMandateRequest req) {
        DirectDebitMandate m = mandates.findById(mandateId).orElseThrow(() ->
                new MandateOperationException("Mandate not found"));
        if (!m.getUser().getId().equals(caller.userId())) {
            throw new MandateOperationException("Mandate not found");
        }
        if (m.getStatus() != MandateStatus.ACTIVATED) {
            throw new MandateOperationException(
                    "Mandate is not ACTIVATED (current: " + m.getStatus() + "). "
                            + "Complete authorization before debiting.");
        }
        if (req.amount().compareTo(m.getMandateAmount()) > 0) {
            throw new MandateOperationException(
                    "Debit amount exceeds the mandate ceiling (" + m.getMandateAmount() + ")");
        }
        return runDebit(m, req.amount(), req.narration(), null, null);
    }

    /**
     * Programmatic debit used by ContributionService when a member
     * submits a DIRECT_DEBIT contribution. The contribution's UUID is
     * used to derive a stable payment reference so a retry on the same
     * contribution reuses the same Monnify debit.
     */
    @Transactional
    public MandateDebitResponse debitForContribution(User payer,
                                                     UUID contributionId,
                                                     BigDecimal amount,
                                                     String groupName) {
        DirectDebitMandate m = mandates.findFirstByUserIdAndStatus(
                payer.getId(), MandateStatus.ACTIVATED
        ).orElseThrow(() -> new MandateOperationException(
                "No ACTIVATED mandate on file — the member must create and authorize a mandate first."));

        String paymentReference = DEBIT_REF_PREFIX + contributionId;
        // If the same contribution retried, return the existing debit.
        Optional<MandateDebit> existing = debits.findByPaymentReference(paymentReference);
        if (existing.isPresent()) {
            return toDebitResponse(existing.get());
        }
        return runDebit(m, amount,
                "Esusu contribution to " + groupName,
                contributionId,
                null);
    }

    private MandateDebitResponse runDebit(DirectDebitMandate m,
                                          BigDecimal amount,
                                          String narration,
                                          UUID contributionId,
                                          UUID loanId) {
        String paymentReference = contributionId != null
                ? DEBIT_REF_PREFIX + contributionId
                : DEBIT_REF_PREFIX + UUID.randomUUID();

        MandateDebit d = new MandateDebit();
        d.setMandate(m);
        d.setPaymentReference(paymentReference);
        d.setAmount(amount);
        d.setNarration(narration);
        d.setContributionId(contributionId);
        d.setLoanId(loanId);
        d.setStatus(MandateDebitStatus.PENDING);
        debits.save(d);

        String email = m.getUser().getEmail() != null
                ? m.getUser().getEmail()
                : "member-" + m.getUser().getId().toString().substring(0, 8) + "@esusu.test";
        DebitMandateEnvelope env;
        try {
            env = client.debit(m.getMonnifyMandateCode(), amount, paymentReference, narration, email);
        } catch (MonnifyApiException e) {
            d.setStatus(MandateDebitStatus.FAILED);
            d.setFailureReason(truncate(e.getResponseBody() == null ? e.getMessage() : e.getResponseBody(), 512));
            debits.save(d);
            throw new MandateOperationException(
                    "Mandate debit failed at Monnify: " + (e.getResponseBody() == null ? e.getMessage() : e.getResponseBody()), e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            d.setStatus(MandateDebitStatus.FAILED);
            d.setFailureReason(env == null ? "no response" : env.responseMessage());
            debits.save(d);
            throw new MandateOperationException(
                    "Mandate debit rejected: " + (env == null ? "no response" : env.responseMessage()));
        }
        d.setMonnifyTxnRef(env.responseBody().transactionReference());
        String status = env.responseBody().status();
        if ("SUCCESS".equalsIgnoreCase(status)) {
            d.setStatus(MandateDebitStatus.SUCCESS);
            d.setCompletedAt(Instant.now());
        } else if ("FAILED".equalsIgnoreCase(status)) {
            d.setStatus(MandateDebitStatus.FAILED);
            d.setFailureReason(truncate(env.responseBody().message(), 512));
        } // else PENDING — leave the row; caller can requery.
        debits.save(d);
        log.info("Mandate debit paymentReference={} status={}", paymentReference, d.getStatus());
        return toDebitResponse(d);
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<DirectDebitMandateResponse> listMine(AuthenticatedUser caller, Pageable pageable) {
        return mandates.findByUserId(caller.userId(), pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public DirectDebitMandateResponse getById(AuthenticatedUser caller, UUID mandateId) {
        DirectDebitMandate m = mandates.findById(mandateId).orElseThrow(() ->
                new MandateOperationException("Mandate not found"));
        if (!m.getUser().getId().equals(caller.userId())) {
            throw new MandateOperationException("Mandate not found");
        }
        return toResponse(m);
    }

    /** Convenience for the ContributionService — the caller's ACTIVATED mandate, if any. */
    @Transactional(readOnly = true)
    public Optional<DirectDebitMandate> findActiveMandateFor(UUID userId) {
        return mandates.findFirstByUserIdAndStatus(userId, MandateStatus.ACTIVATED);
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    /** Maps Monnify's mandate body onto the local row's mutable fields. */
    private void applyMonnifyBody(DirectDebitMandate m, MandateBody body) {
        if (body.mandateCode() != null) m.setMonnifyMandateCode(body.mandateCode());
        if (body.customerAccountName() != null) m.setPayerAccountName(body.customerAccountName());
        if (body.authorizationLink() != null) m.setAuthorizationLink(body.authorizationLink());
        if (body.authorizationMessage() != null) m.setAuthorizationMessage(body.authorizationMessage());
        m.setStartDate(parseInstant(body.startDate()));
        m.setEndDate(parseInstant(body.endDate()));
        m.setStatus(mapStatus(body.mandateStatus()));
        if (m.getStatus() == MandateStatus.ACTIVATED && m.getActivatedAt() == null) {
            m.setActivatedAt(Instant.now());
        }
    }

    private static MandateStatus mapStatus(String raw) {
        if (raw == null) return MandateStatus.PENDING;
        // Monnify occasionally returns space-separated ("PENDING AUTHORIZATION")
        // instead of underscored — normalise both shapes.
        String norm = raw.replace(' ', '_').toUpperCase();
        try {
            return MandateStatus.valueOf(norm);
        } catch (IllegalArgumentException e) {
            log.warn("Unknown mandate status from Monnify: {} — defaulting to PENDING", raw);
            return MandateStatus.PENDING;
        }
    }

    private static Instant parseInstant(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Instant.parse(s);
        } catch (DateTimeParseException e) {
            // Monnify sometimes returns "yyyy-MM-dd'T'HH:mm:ss.SSSXXX" — try a permissive parse.
            try {
                return java.time.OffsetDateTime.parse(s).toInstant();
            } catch (DateTimeParseException e2) {
                log.warn("Unparseable timestamp from Monnify: {}", s);
                return null;
            }
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private DirectDebitMandateResponse toResponse(DirectDebitMandate m) {
        return new DirectDebitMandateResponse(
                m.getId(),
                m.getUser().getId(),
                m.getMerchantReference(),
                m.getMonnifyMandateCode(),
                m.getStatus(),
                m.getMandateAmount(),
                m.getDescription(),
                m.getPayerAccountNumber(),
                m.getPayerAccountBankCode(),
                m.getPayerAccountName(),
                m.getAuthorizationLink(),
                m.getAuthorizationMessage(),
                m.getStartDate(),
                m.getEndDate(),
                m.getActivatedAt(),
                m.getCancelledAt(),
                m.getFailureReason(),
                m.getCreatedAt()
        );
    }

    private MandateDebitResponse toDebitResponse(MandateDebit d) {
        return new MandateDebitResponse(
                d.getId(),
                d.getMandate().getId(),
                d.getPaymentReference(),
                d.getAmount(),
                d.getNarration(),
                d.getMonnifyTxnRef(),
                d.getStatus(),
                d.getFailureReason(),
                d.getContributionId(),
                d.getLoanId(),
                d.getCompletedAt(),
                d.getCreatedAt()
        );
    }
}
