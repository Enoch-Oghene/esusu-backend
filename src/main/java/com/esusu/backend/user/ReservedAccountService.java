package com.esusu.backend.user;

import com.esusu.backend.contribution.ContributionOperationException;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupMembership;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyReservedAccountClient;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.dto.ReservedAccountResponse;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provisions and reads Monnify reserved accounts used for group
 * contribution collection.
 *
 * <p>Phase 5 covers GROUP-typed reserved accounts only. PERSONAL
 * reserved accounts (one per user, provisioned during Phase 3 KYC)
 * are a natural follow-up but not needed to smoke-test the
 * contribution flow.
 *
 * <p>Provisioning is idempotent: if the group already has an ACTIVE
 * reserved account, {@link #ensureForGroup} returns it rather than
 * calling Monnify a second time.
 */
@Service
@Profile("!test")
public class ReservedAccountService {

    private static final Logger log = LoggerFactory.getLogger(ReservedAccountService.class);

    private static final String ACCOUNT_REF_PREFIX = "esusu-group-";

    private final ReservedAccountRepository accounts;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final MonnifyReservedAccountClient monnifyClient;

    public ReservedAccountService(ReservedAccountRepository accounts,
                                  GroupRepository groups,
                                  GroupMembershipRepository memberships,
                                  MonnifyReservedAccountClient monnifyClient) {
        this.accounts = accounts;
        this.groups = groups;
        this.memberships = memberships;
        this.monnifyClient = monnifyClient;
    }

    /**
     * Provisions the group's reserved account if one doesn't already exist.
     * Only the group creator can trigger provisioning.
     */
    @Transactional
    public ReservedAccountResponse ensureForGroup(AuthenticatedUser caller, UUID groupId) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new ContributionOperationException("Group not found"));

        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new ContributionOperationException(
                    "Only the group creator can provision the reserved account");
        }

        // Idempotency short-circuit — reuse the existing ACTIVE account.
        return accounts.findActiveByGroupId(groupId)
                .map(this::toResponse)
                .orElseGet(() -> provisionNew(g));
    }

    /**
     * Reads the group's reserved account details. Any ACTIVE member
     * (or the creator) can see it — that's the point: members transfer
     * to this account to contribute.
     */
    @Transactional(readOnly = true)
    public ReservedAccountResponse getForGroup(AuthenticatedUser caller, UUID groupId) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new ContributionOperationException("Group not found"));
        if (!g.getCreator().getId().equals(caller.userId())
                && !isActiveMember(groupId, caller.userId())) {
            throw new ContributionOperationException("Group not found");
        }
        return accounts.findActiveByGroupId(groupId)
                .map(this::toResponse)
                .orElseThrow(() -> new ContributionOperationException(
                        "No reserved account provisioned yet - creator must call POST /reserved-account"));
    }

    // ------------------------------------------------------------------------
    // Internal
    // ------------------------------------------------------------------------

    private ReservedAccountResponse provisionNew(Group g) {
        String accountRef = ACCOUNT_REF_PREFIX + g.getId();
        String accountName = "Esusu " + truncate(g.getName(), 40);
        // Monnify requires a customer email/name; we use the creator's phone
        // as an identity anchor — no real name field yet (Phase 3 signup).
        String customerName = g.getCreator().getPhone();
        String customerEmail = g.getCreator().getEmail() != null
                ? g.getCreator().getEmail()
                : g.getCreator().getPhone() + "@esusu.local";

        MonnifyReservedAccountClient.ReserveAccountEnvelope env;
        try {
            env = monnifyClient.reserve(accountRef, accountName, customerEmail, customerName);
        } catch (MonnifyApiException e) {
            log.warn("Monnify Reserve Account failed groupId={}: {} ({})",
                    g.getId(), e.getStatus(), e.getMessage());
            throw new ContributionOperationException(
                    "Payment provider unavailable - please try again.");
        }
        if (!env.requestSuccessful() || env.responseBody() == null
                || env.responseBody().accounts() == null
                || env.responseBody().accounts().isEmpty()) {
            throw new ContributionOperationException(
                    "Monnify Reserve Account returned no accounts: " + env.responseMessage());
        }

        // Monnify returns one entry per partner bank; we persist ONE
        // canonical account (the first, typically Moniepoint MFB) as the
        // headline account_number the customer sees. The full list of
        // accounts is available via a re-read from Monnify if needed —
        // we don't mirror it locally in Phase 5.
        MonnifyReservedAccountClient.ReserveAccountEnvelope.ReserveAccountBody.BankAccount first =
                env.responseBody().accounts().get(0);

        ReservedAccount ra = new ReservedAccount();
        ra.setGroup(g);
        ra.setMonnifyAccountReference(env.responseBody().accountReference());
        ra.setAccountNumber(first.accountNumber());
        ra.setBankName(first.bankName());
        ra.setAccountType(AccountType.GROUP);
        ra.setStatus(ReservedAccountStatus.ACTIVE);
        accounts.save(ra);

        log.info("Reserved account provisioned groupId={} accountNumber={} bank={}",
                g.getId(), first.accountNumber(), first.bankName());
        return toResponse(ra);
    }

    private boolean isActiveMember(UUID groupId, UUID userId) {
        return memberships.existsByGroupIdAndUserIdAndStatus(groupId, userId, MembershipStatus.ACTIVE);
    }

    private ReservedAccountResponse toResponse(ReservedAccount ra) {
        // We use the (Monnify-returned) accountName on the entity's Group
        // rather than a separate column — Group.name is what shows up on
        // the payer's confirmation. Callers deriving the display name should
        // read the Group; this response gives them just the bank details.
        // For Phase 5 we synthesize a display accountName from the group's name.
        String displayName = ra.getGroup() != null
                ? "Esusu " + truncate(ra.getGroup().getName(), 40)
                : ra.getMonnifyAccountReference();
        return new ReservedAccountResponse(
                ra.getId(),
                ra.getAccountNumber(),
                displayName,
                ra.getBankName(),
                ra.getAccountType(),
                ra.getStatus()
        );
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }
}
