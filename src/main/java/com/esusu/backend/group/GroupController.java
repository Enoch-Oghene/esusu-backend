package com.esusu.backend.group;

import com.esusu.backend.group.dto.CreateGroupRequest;
import com.esusu.backend.group.dto.GroupResponse;
import com.esusu.backend.group.dto.GroupSummary;
import com.esusu.backend.group.dto.MembershipResponse;
import com.esusu.backend.group.dto.PayoutScheduleResponse;
import com.esusu.backend.group.dto.SetPayoutOrderRequest;
import com.esusu.backend.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


/**
 * Group lifecycle endpoints.
 *
 * <p><b>Tier-gate philosophy:</b> only endpoints that move money or
 * grant control over money keep {@code @PreAuthorize} tier checks
 * (payout-order changes, member remove/approve). Structural actions —
 * creating a group, joining a group, browsing, leaving — are open at
 * {@code KYC_TIER_0} so a freshly-signed-up invitee can join immediately
 * from an invite link without a KYC round-trip first.
 *
 * <p>This also side-steps the JWT-staleness issue documented on
 * {@link AuthenticatedUser}: after a KYC promotion the DB shows the new
 * tier but the JWT still carries the pre-promotion tier until the next
 * login. Structural gates read from that stale JWT and would reject
 * users who are legitimately promoted. Money-moving gates keep the
 * check because the corresponding services also re-validate against
 * fresh DB state before touching funds.
 */
@RestController
@RequestMapping("/api/v1/groups")
@Profile("!test")
public class GroupController {

    private final GroupService groups;

    public GroupController(GroupService groups) {
        this.groups = groups;
    }

    // ------------------------------------------------------------------------
    // Create — open to any authenticated user. Creating a group does not
    // move money; the reserved-account provisioning inside {@code GroupService.create}
    // is a Monnify VA setup call, not a payment. Contribution and payout
    // actions on the group carry their own tier gates.
    // ------------------------------------------------------------------------

    @PostMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<GroupResponse> create(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody CreateGroupRequest req) {
        GroupResponse resp = groups.create(caller, req);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    // ------------------------------------------------------------------------
    // Browse — Tier 0+ (any authenticated user); private groups filtered out
    // ------------------------------------------------------------------------

    @GetMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<GroupSummary> browse(
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return groups.browsePublic(pageable);
    }

    // ------------------------------------------------------------------------
    // Get by id — auth required; private groups gated to members
    // ------------------------------------------------------------------------

    @GetMapping("/{groupId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public GroupResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId) {
        return groups.getById(caller, groupId);
    }

    // ------------------------------------------------------------------------
    // Join — open at Tier 0. Joining does not move money; it creates a
    // membership row. The first contribution the member attempts to make
    // will require the tier configured on the contribution endpoint.
    // Opening this gate lets a fresh invitee accept an invite link
    // straight after signup without a full KYC round-trip first.
    // ------------------------------------------------------------------------

    @PostMapping("/{groupId}/join")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MembershipResponse join(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId) {
        return groups.requestJoin(caller, groupId);
    }

    @PostMapping("/{groupId}/leave")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MembershipResponse leave(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId) {
        return groups.leave(caller, groupId);
    }

    // ------------------------------------------------------------------------
    // Approve / remove — creator only (checked in service).
    // Kept at TIER_0 at the controller so JWT staleness doesn't block a
    // legitimate creator; service enforces the creator-only rule against
    // fresh DB state.
    // ------------------------------------------------------------------------

    @PostMapping("/{groupId}/members/{userId}/approve")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MembershipResponse approve(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PathVariable UUID userId) {
        return groups.approve(caller, groupId, userId);
    }

    @PostMapping("/{groupId}/members/{userId}/remove")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public MembershipResponse remove(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PathVariable UUID userId) {
        return groups.remove(caller, groupId, userId);
    }

    // ------------------------------------------------------------------------
    // Payout order + schedule — creator-only actions (service enforces).
    // ------------------------------------------------------------------------

    @PutMapping("/{groupId}/payout-order")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public PayoutScheduleResponse setPayoutOrder(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @Valid @RequestBody SetPayoutOrderRequest req) {
        return groups.setPayoutOrder(caller, groupId, req);
    }

    @GetMapping("/{groupId}/payout-schedule")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public PayoutScheduleResponse schedule(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId) {
        return groups.getSchedule(caller, groupId);
    }
}