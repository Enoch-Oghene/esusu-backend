package com.esusu.backend.wallet;

import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupOperationException;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read endpoints for wallets — personal and group. Wallets are
 * lazy-provisioned on first read; a member with no contributions or
 * payouts still gets a valid balance-of-zero response.
 *
 * <p>Visibility:
 * <ul>
 *   <li>Personal wallet: only the owner sees it via {@code /users/me/wallet}.</li>
 *   <li>Group wallet: any ACTIVE member (or the creator) sees it.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class WalletController {

    private final WalletService walletService;
    private final UserRepository users;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;

    public WalletController(WalletService walletService,
                            UserRepository users,
                            GroupRepository groups,
                            GroupMembershipRepository memberships) {
        this.walletService = walletService;
        this.users = users;
        this.groups = groups;
        this.memberships = memberships;
    }

    @GetMapping("/users/me/wallet")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public WalletResponse mine(@AuthenticationPrincipal AuthenticatedUser caller) {
        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));
        Wallet w = walletService.ensureFor(u);
        return toResponse(w);
    }

    @GetMapping("/groups/{groupId}/wallet")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public WalletResponse forGroup(@AuthenticationPrincipal AuthenticatedUser caller,
                                   @PathVariable UUID groupId) {
        Group g = groups.findById(groupId).orElseThrow(() ->
                new GroupOperationException("Group not found"));
        boolean canSee = g.getCreator().getId().equals(caller.userId())
                || memberships.existsByGroupIdAndUserIdAndStatus(
                        groupId, caller.userId(), MembershipStatus.ACTIVE);
        if (!canSee) {
            // Same not-found-vs-forbidden pattern as elsewhere.
            throw new GroupOperationException("Group not found");
        }
        Wallet w = walletService.ensureFor(g);
        return toResponse(w);
    }

    private WalletResponse toResponse(Wallet w) {
        return new WalletResponse(
                w.getId(),
                w.getBalance(),
                w.getAvailableBalance(),
                w.getMonnifyWalletReference(),
                w.getUser() != null ? w.getUser().getId() : null,
                w.getGroup() != null ? w.getGroup().getId() : null
        );
    }

    public record WalletResponse(
            UUID id,
            BigDecimal balance,
            BigDecimal availableBalance,
            String monnifyWalletReference,
            UUID userId,
            UUID groupId
    ) {
    }
}
