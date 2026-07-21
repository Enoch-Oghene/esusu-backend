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


@RestController
@RequestMapping("/api/v1/groups")
@Profile("!test")
public class GroupController {

    private final GroupService groups;

    public GroupController(GroupService groups) {
        this.groups = groups;
    }

    // ------------------------------------------------------------------------
    // Create — Tier 2+ per spec §4
    // ------------------------------------------------------------------------

    @PostMapping
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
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
    // Join — Tier 1+ per spec §4
    // ------------------------------------------------------------------------

    @PostMapping("/{groupId}/join")
    @PreAuthorize("hasAuthority('KYC_TIER_1')")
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
    // Approve / remove — creator only (checked in service)
    // ------------------------------------------------------------------------

    @PostMapping("/{groupId}/members/{userId}/approve")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public MembershipResponse approve(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PathVariable UUID userId) {
        return groups.approve(caller, groupId, userId);
    }

    @PostMapping("/{groupId}/members/{userId}/remove")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public MembershipResponse remove(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PathVariable UUID userId) {
        return groups.remove(caller, groupId, userId);
    }

    // ------------------------------------------------------------------------
    // Payout order + schedule
    // ------------------------------------------------------------------------

    @PutMapping("/{groupId}/payout-order")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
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
