package com.esusu.backend.subaccount;

import com.esusu.backend.audit.Auditable;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifySubAccountClient;
import com.esusu.backend.monnify.MonnifySubAccountClient.SubAccountBody;
import com.esusu.backend.monnify.MonnifySubAccountClient.SubAccountListEnvelope;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.subaccount.dto.CreateSubAccountRequest;
import com.esusu.backend.subaccount.dto.SubAccountResponse;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sub-account lifecycle. Two ownership modes:
 * <ul>
 *   <li>Group-scoped — the group creator registers sub-accounts that
 *   can appear in {@code incomeSplitConfig} on future group payments
 *   (e.g. platform fee, admin fee).</li>
 *   <li>User-scoped — a member registers a personal sub-account (e.g.
 *   their family's shared account as a payout target).</li>
 * </ul>
 *
 * <p>The DB CHECK constraint guarantees exactly one of {@code group_id}
 * or {@code user_id} is set — this service exposes two entry points so
 * ownership is unambiguous at the API boundary.
 */
@Service
@Profile("!test")
public class SubAccountService {

    private static final Logger log = LoggerFactory.getLogger(SubAccountService.class);

    private final SubAccountRepository subAccounts;
    private final GroupRepository groups;
    private final UserRepository users;
    private final MonnifySubAccountClient client;

    public SubAccountService(SubAccountRepository subAccounts,
                             GroupRepository groups,
                             UserRepository users,
                             MonnifySubAccountClient client) {
        this.subAccounts = subAccounts;
        this.groups = groups;
        this.users = users;
        this.client = client;
    }

    // ------------------------------------------------------------------------
    // Create — group-scoped
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "SUBACCOUNT_CREATE_GROUP", entityType = "SubAccount")
    public SubAccountResponse createForGroup(AuthenticatedUser caller, UUID groupId, CreateSubAccountRequest req) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new SubAccountOperationException("Group not found"));
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new SubAccountOperationException("Group not found");
        }
        SubAccount sa = registerAtMonnify(req);
        sa.setGroup(g);
        subAccounts.save(sa);
        log.info("Group sub-account created id={} groupId={} monnifyCode={}",
                sa.getId(), groupId, sa.getMonnifySubAccountCode());
        return toResponse(sa);
    }

    // ------------------------------------------------------------------------
    // Create — user-scoped
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "SUBACCOUNT_CREATE_USER", entityType = "SubAccount")
    public SubAccountResponse createForMe(AuthenticatedUser caller, CreateSubAccountRequest req) {
        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));
        SubAccount sa = registerAtMonnify(req);
        sa.setUser(u);
        subAccounts.save(sa);
        log.info("User sub-account created id={} userId={} monnifyCode={}",
                sa.getId(), u.getId(), sa.getMonnifySubAccountCode());
        return toResponse(sa);
    }

    // ------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<SubAccountResponse> listForGroup(AuthenticatedUser caller, UUID groupId) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new SubAccountOperationException("Group not found"));
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new SubAccountOperationException("Group not found");
        }
        return subAccounts.findActiveByGroupId(groupId).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<SubAccountResponse> listForMe(AuthenticatedUser caller) {
        return subAccounts.findActiveByUserId(caller.userId()).stream().map(this::toResponse).toList();
    }

    // ------------------------------------------------------------------------
    // Delete
    // ------------------------------------------------------------------------

    @Transactional
    @Auditable(action = "SUBACCOUNT_DELETE", entityType = "SubAccount")
    public void delete(AuthenticatedUser caller, UUID subAccountId) {
        SubAccount sa = subAccounts.findById(subAccountId).orElseThrow(() ->
                new SubAccountOperationException("Sub-account not found"));
        if (sa.getDeletedAt() != null) return;

        boolean allowed = (sa.getUser() != null && sa.getUser().getId().equals(caller.userId()))
                || (sa.getGroup() != null && sa.getGroup().getCreator().getId().equals(caller.userId()));
        if (!allowed) {
            throw new SubAccountOperationException("Sub-account not found");
        }

        try {
            client.delete(sa.getMonnifySubAccountCode());
        } catch (MonnifyApiException e) {
            // We still soft-delete locally even if Monnify errors — worst
            // case we get an orphaned Monnify sub-account which shouldn't
            // cause us any active harm.
            log.warn("Monnify sub-account delete errored (code={}): {}",
                    sa.getMonnifySubAccountCode(), e.getMessage());
        }
        sa.setStatus(SubAccountStatus.DELETED);
        sa.setDeletedAt(Instant.now());
        subAccounts.save(sa);
        log.info("Sub-account {} soft-deleted", subAccountId);
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private SubAccount registerAtMonnify(CreateSubAccountRequest req) {
        SubAccountListEnvelope env;
        try {
            env = client.create(
                    req.bankCode(),
                    req.accountNumber(),
                    req.email(),
                    req.defaultSplitPercentage()
            );
        } catch (MonnifyApiException e) {
            throw new SubAccountOperationException(
                    "Monnify rejected the sub-account: "
                            + (e.getResponseBody() == null ? e.getMessage() : e.getResponseBody()), e);
        }
        if (env == null || !env.requestSuccessful()
                || env.responseBody() == null || env.responseBody().isEmpty()) {
            throw new SubAccountOperationException(
                    "Monnify sub-account create returned no body: "
                            + (env == null ? "no response" : env.responseMessage()));
        }
        SubAccountBody body = env.responseBody().get(0);
        SubAccount sa = new SubAccount();
        sa.setMonnifySubAccountCode(body.subAccountCode());
        sa.setLabel(req.label());
        sa.setBankCode(body.bankCode() != null ? body.bankCode() : req.bankCode());
        sa.setAccountNumber(body.accountNumber() != null ? body.accountNumber() : req.accountNumber());
        sa.setAccountName(body.accountName());
        sa.setBankName(body.bankName());
        sa.setEmail(body.email() != null ? body.email() : req.email());
        sa.setDefaultSplitPercentage(
                body.defaultSplitPercentage() != null
                        ? body.defaultSplitPercentage()
                        : req.defaultSplitPercentage()
        );
        sa.setStatus(SubAccountStatus.ACTIVE);
        return sa;
    }

    private SubAccountResponse toResponse(SubAccount sa) {
        return new SubAccountResponse(
                sa.getId(),
                sa.getGroup() != null ? sa.getGroup().getId() : null,
                sa.getUser()  != null ? sa.getUser().getId()  : null,
                sa.getMonnifySubAccountCode(),
                sa.getLabel(),
                sa.getBankCode(),
                sa.getBankName(),
                sa.getAccountNumber(),
                sa.getAccountName(),
                sa.getEmail(),
                sa.getDefaultSplitPercentage(),
                sa.getStatus(),
                sa.getCreatedAt()
        );
    }
}
