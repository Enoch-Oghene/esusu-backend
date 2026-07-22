package com.esusu.backend.invoice;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupMembership;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.invoice.dto.CreateInvoiceRequest;
import com.esusu.backend.invoice.dto.InvoiceResponse;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyInvoiceClient;
import com.esusu.backend.monnify.MonnifyInvoiceClient.InvoiceEnvelope;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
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
 * Group-scoped invoicing. Only the group creator (admin) can issue an
 * invoice; only the recipient or the admin can view it. When paid
 * (via webhook or diagnostic), the invoice transitions to PAID — a
 * future phase will materialize a matching Contribution row against
 * the group so the group's contribution schedule benefits from the
 * payment.
 */
@Service
@Profile("!test")
public class InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);

    private static final String INVOICE_REF_PREFIX = "esusu-invoice-";

    /**
     * Where Monnify redirects the payer after a hosted-checkout invoice.
     * Overridable via {@code ESUSU_CHECKOUT_REDIRECT_URL} so we can
     * point at prod / staging without a code change. Same env var the
     * ContributionService uses in later revisions.
     */
    private final String redirectUrl;

    private final InvoiceRepository invoices;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final UserRepository users;
    private final MonnifyInvoiceClient client;

    public InvoiceService(InvoiceRepository invoices,
                          GroupRepository groups,
                          GroupMembershipRepository memberships,
                          UserRepository users,
                          MonnifyInvoiceClient client,
                          @Value("${esusu.checkout.redirect-url:https://my-esusuuu.vercel.app/checkout/return}")
                          String redirectUrl) {
        this.invoices = invoices;
        this.groups = groups;
        this.memberships = memberships;
        this.users = users;
        this.client = client;
        this.redirectUrl = redirectUrl;
    }

    // ------------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "INVOICE_CREATE", entityType = "Invoice")
    public InvoiceResponse create(AuthenticatedUser caller, UUID groupId, CreateInvoiceRequest req) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new InvoiceOperationException("Group not found"));
        if (g.getStatus() != GroupStatus.ACTIVE) {
            throw new InvoiceOperationException(
                    "Group is not ACTIVE (status=" + g.getStatus() + ")");
        }
        if (!g.getCreator().getId().equals(caller.userId())) {
            // Only the group creator can send invoices to members. Return
            // "not found" to hide the group's existence from non-creators.
            throw new InvoiceOperationException("Group not found");
        }

        // Recipient must be an ACTIVE member of the group.
        GroupMembership recipientMembership = memberships
                .findByGroupIdAndUserId(groupId, req.recipientUserId())
                .orElseThrow(() -> new InvoiceOperationException(
                        "Recipient is not a member of this group"));
        if (recipientMembership.getStatus() != MembershipStatus.ACTIVE) {
            throw new InvoiceOperationException(
                    "Recipient is not ACTIVE (status=" + recipientMembership.getStatus() + ")");
        }

        User issuer = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));
        User recipient = users.findById(req.recipientUserId()).orElseThrow(() ->
                new InvoiceOperationException("Recipient not found"));

        Invoice inv = new Invoice();
        inv.setGroup(g);
        inv.setIssuedBy(issuer);
        inv.setRecipient(recipient);
        inv.setInvoiceReference(INVOICE_REF_PREFIX + UUID.randomUUID());
        inv.setAmount(req.amount());
        inv.setDescription(req.description() == null || req.description().isBlank()
                ? "Contribution to " + g.getName()
                : req.description());
        inv.setStatus(InvoiceStatus.PENDING);
        inv.setExpiryDate(req.expiryDate());
        invoices.save(inv);

        String recipientName = "Esusu Member " + recipient.getId().toString().substring(0, 8);
        String recipientEmail = recipient.getEmail() != null
                ? recipient.getEmail()
                : "member-" + recipient.getId().toString().substring(0, 8) + "@esusu.test";

        InvoiceEnvelope env;
        try {
            env = client.create(
                    inv.getInvoiceReference(),
                    inv.getAmount(),
                    inv.getDescription(),
                    recipientName,
                    recipientEmail,
                    inv.getExpiryDate(),
                    redirectUrl
            );
        } catch (MonnifyApiException e) {
            inv.setStatus(InvoiceStatus.FAILED);
            inv.setFailureReason(truncate(e.getResponseBody() == null ? e.getMessage() : e.getResponseBody(), 512));
            invoices.save(inv);
            throw new InvoiceOperationException(
                    "Invoice creation failed at Monnify: "
                            + (e.getResponseBody() == null ? e.getMessage() : e.getResponseBody()), e);
        }
        if (env == null || !env.requestSuccessful() || env.responseBody() == null) {
            inv.setStatus(InvoiceStatus.FAILED);
            inv.setFailureReason(env == null ? "no response" : env.responseMessage());
            invoices.save(inv);
            throw new InvoiceOperationException(
                    "Invoice creation rejected: " + (env == null ? "no response" : env.responseMessage()));
        }

        applyMonnifyBody(inv, env.responseBody());
        invoices.save(inv);
        log.info("Invoice created id={} groupId={} recipient={} amount={} monnifyRef={}",
                inv.getId(), groupId, recipient.getId(), inv.getAmount(), inv.getInvoiceReference());
        return toResponse(inv);
    }

    // ------------------------------------------------------------------------
    // Cancel
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "INVOICE_CANCEL", entityType = "Invoice")
    public InvoiceResponse cancel(AuthenticatedUser caller, UUID invoiceId) {
        Invoice inv = loadForCaller(caller, invoiceId);
        // Only issuer (creator) can cancel — recipients can view but not cancel.
        if (!inv.getIssuedBy().getId().equals(caller.userId())) {
            throw new InvoiceOperationException("Only the issuer can cancel this invoice");
        }
        if (inv.getStatus() == InvoiceStatus.CANCELLED) {
            return toResponse(inv);
        }
        if (inv.getStatus() == InvoiceStatus.PAID) {
            throw new InvoiceOperationException("Cannot cancel a PAID invoice");
        }

        try {
            InvoiceEnvelope env = client.cancel(inv.getInvoiceReference());
            if (env == null || !env.requestSuccessful()) {
                // Monnify rejected — surface the message but don't
                // transition the row (still PENDING).
                throw new InvoiceOperationException("Cancel rejected: "
                        + (env == null ? "no response" : env.responseMessage()));
            }
        } catch (MonnifyApiException e) {
            throw new InvoiceOperationException("Invoice cancel failed at Monnify.", e);
        }
        inv.setStatus(InvoiceStatus.CANCELLED);
        inv.setCancelledAt(Instant.now());
        invoices.save(inv);
        log.info("Invoice {} cancelled", invoiceId);
        return toResponse(inv);
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public InvoiceResponse getById(AuthenticatedUser caller, UUID invoiceId) {
        return toResponse(loadForCaller(caller, invoiceId));
    }

    @Transactional(readOnly = true)
    public Page<InvoiceResponse> listMineAsRecipient(AuthenticatedUser caller, Pageable pageable) {
        return invoices.findByRecipientId(caller.userId(), pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<InvoiceResponse> listByGroup(AuthenticatedUser caller, UUID groupId, Pageable pageable) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new InvoiceOperationException("Group not found"));
        // Group's invoices: only the creator can list. Recipients see
        // their own via listMineAsRecipient.
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new InvoiceOperationException("Group not found");
        }
        return invoices.findByGroupId(groupId, pageable).map(this::toResponse);
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private Invoice loadForCaller(AuthenticatedUser caller, UUID invoiceId) {
        Invoice inv = invoices.findById(invoiceId).orElseThrow(() ->
                new InvoiceOperationException("Invoice not found"));
        boolean authorised = inv.getRecipient().getId().equals(caller.userId())
                || inv.getIssuedBy().getId().equals(caller.userId());
        if (!authorised) {
            throw new InvoiceOperationException("Invoice not found");
        }
        return inv;
    }

    private void applyMonnifyBody(Invoice inv, MonnifyInvoiceClient.InvoiceBody body) {
        if (body.checkoutUrl() != null)   inv.setCheckoutUrl(body.checkoutUrl());
        if (body.accountNumber() != null) inv.setBankAccountNumber(body.accountNumber());
        if (body.accountName() != null)   inv.setBankAccountName(body.accountName());
        if (body.bankName() != null)      inv.setBankName(body.bankName());
        if (body.bankCode() != null)      inv.setBankCode(body.bankCode());
        inv.setStatus(mapStatus(body.invoiceStatus(), inv.getStatus()));
    }

    private static InvoiceStatus mapStatus(String raw, InvoiceStatus current) {
        if (raw == null) return current;
        try {
            return InvoiceStatus.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("Unknown invoice status from Monnify: {} — leaving {}", raw, current);
            return current;
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private InvoiceResponse toResponse(Invoice inv) {
        return new InvoiceResponse(
                inv.getId(),
                inv.getGroup().getId(),
                inv.getRecipient().getId(),
                inv.getIssuedBy().getId(),
                inv.getInvoiceReference(),
                inv.getAmount(),
                inv.getDescription(),
                inv.getStatus(),
                inv.getCheckoutUrl(),
                inv.getBankAccountNumber(),
                inv.getBankAccountName(),
                inv.getBankName(),
                inv.getBankCode(),
                inv.getExpiryDate(),
                inv.getPaidAt(),
                inv.getCancelledAt(),
                inv.getFailureReason(),
                inv.getCreatedAt()
        );
    }
}
