package com.esusu.backend.group;

import com.esusu.backend.group.dto.CreateGroupRequest;
import com.esusu.backend.group.dto.GroupResponse;
import com.esusu.backend.group.dto.GroupSummary;
import com.esusu.backend.group.dto.MembershipResponse;
import com.esusu.backend.group.dto.PayoutScheduleResponse;
import com.esusu.backend.group.dto.SetPayoutOrderRequest;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!test")
public class GroupService {

    private static final Logger log = LoggerFactory.getLogger(GroupService.class);

    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final UserRepository users;

    public GroupService(GroupRepository groups,
                        GroupMembershipRepository memberships,
                        UserRepository users) {
        this.groups = groups;
        this.memberships = memberships;
        this.users = users;
    }

    // ------------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------------

    @Transactional
    public GroupResponse create(AuthenticatedUser caller, CreateGroupRequest req) {
        validateCreatePayload(req);

        User creator = users.findById(caller.userId())
                .orElseThrow(() -> new IllegalStateException(
                        "Authenticated user " + caller.userId() + " missing from DB"));

        Group g = new Group();
        g.setName(req.name().trim());
        g.setType(req.type());
        g.setCreator(creator);
        g.setContributionAmount(req.contributionAmount());
        g.setFrequency(req.frequency());
        g.setCycleStartDate(req.cycleStartDate());
        g.setStatus(GroupStatus.ACTIVE);
        g.setVisibility(req.visibility());
        g.setMinTrustScore(req.minTrustScore());
        g.setAllowsInternationalContributions(req.allowsInternationalContributions());
        g.setTargetAmount(req.targetAmount());
        g.setTargetDate(req.targetDate());
        groups.save(g);

        // Creator lands as an ACTIVE ADMIN member atomically with group creation.
        GroupMembership m = new GroupMembership();
        m.setGroup(g);
        m.setUser(creator);
        m.setRole(MembershipRole.ADMIN);
        m.setStatus(MembershipStatus.ACTIVE);
        m.setJoinedAt(Instant.now());
        memberships.save(m);

        log.info("Group created id={} name={} creator={}", g.getId(), g.getName(), creator.getId());
        return toResponse(g, List.of(m));
    }

    private void validateCreatePayload(CreateGroupRequest req) {
        if (req.cycleStartDate().isBefore(LocalDate.now())) {
            throw new GroupOperationException("cycleStartDate must be today or in the future");
        }
        switch (req.type()) {
            case ROTATING -> {
                if (req.targetAmount() != null || req.targetDate() != null) {
                    throw new GroupOperationException(
                            "targetAmount and targetDate are only for TARGET groups");
                }
            }
            case TARGET -> {
                if (req.targetAmount() == null) {
                    throw new GroupOperationException("TARGET groups require targetAmount");
                }
                if (req.targetDate() != null && req.targetDate().isBefore(req.cycleStartDate())) {
                    throw new GroupOperationException(
                            "targetDate cannot be before cycleStartDate");
                }
            }
        }
    }

    // ------------------------------------------------------------------------
    // Browse / read
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<GroupSummary> browsePublic(Pageable pageable) {
        return groups.findByVisibilityAndStatus(GroupVisibility.PUBLIC, GroupStatus.ACTIVE, pageable)
                .map(g -> toSummary(g, memberships.findByGroupId(g.getId()).size()));
    }

    @Transactional(readOnly = true)
    public GroupResponse getById(AuthenticatedUser caller, UUID groupId) {
        Group g = requireGroup(groupId);
        // Private groups: only visible to members (or the creator).
        if (g.getVisibility() == GroupVisibility.PRIVATE
                && !g.getCreator().getId().equals(caller.userId())
                && !isMember(groupId, caller.userId())) {
            // Return 404 rather than 403 — don't leak that the id exists.
            throw new GroupOperationException("Group not found");
        }
        List<GroupMembership> members = memberships.findByGroupId(groupId);
        return toResponse(g, members);
    }

    // ------------------------------------------------------------------------
    // Join / approve / remove / leave
    // ------------------------------------------------------------------------

    @Transactional
    public MembershipResponse requestJoin(AuthenticatedUser caller, UUID groupId) {
        Group g = requireGroup(groupId);
        if (g.getStatus() != GroupStatus.ACTIVE) {
            throw new GroupOperationException("Cannot join a group that is not ACTIVE");
        }
        if (g.getCreator().getId().equals(caller.userId())) {
            throw new GroupOperationException("Creator is already a member");
        }
        memberships.findByGroupIdAndUserId(groupId, caller.userId()).ifPresent(existing -> {
            switch (existing.getStatus()) {
                case PENDING -> throw new GroupOperationException("Join request already pending");
                case ACTIVE -> throw new GroupOperationException("Already a member");
                case EXITED, DEFAULTED -> throw new GroupOperationException(
                        "You previously left or were removed from this group; the creator must re-invite you");
            }
        });

        User user = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));

        GroupMembership m = new GroupMembership();
        m.setGroup(g);
        m.setUser(user);
        m.setRole(MembershipRole.MEMBER);
        m.setStatus(MembershipStatus.PENDING);
        m.setJoinedAt(Instant.now());  // Recorded here; approval overwrites.
        memberships.save(m);

        log.info("Join requested groupId={} userId={} -> PENDING", groupId, caller.userId());
        return toMembershipResponse(m);
    }

    @Transactional
    public MembershipResponse approve(AuthenticatedUser caller, UUID groupId, UUID userId) {
        Group g = requireGroup(groupId);
        requireCreator(caller, g);

        GroupMembership m = memberships.findByGroupIdAndUserId(groupId, userId)
                .orElseThrow(() -> new GroupOperationException("No membership to approve"));

        if (m.getStatus() != MembershipStatus.PENDING) {
            throw new GroupOperationException(
                    "Cannot approve a membership in status " + m.getStatus());
        }

        m.setStatus(MembershipStatus.ACTIVE);
        m.setJoinedAt(Instant.now());  // Overwrite the request time with the approval time.
        memberships.save(m);
        log.info("Membership approved groupId={} userId={} -> ACTIVE", groupId, userId);
        return toMembershipResponse(m);
    }

    @Transactional
    public MembershipResponse remove(AuthenticatedUser caller, UUID groupId, UUID userId) {
        Group g = requireGroup(groupId);
        requireCreator(caller, g);

        if (g.getCreator().getId().equals(userId)) {
            throw new GroupOperationException("Creator cannot be removed from their own group");
        }

        GroupMembership m = memberships.findByGroupIdAndUserId(groupId, userId)
                .orElseThrow(() -> new GroupOperationException("No such membership"));

        if (m.getStatus() == MembershipStatus.EXITED) {
            throw new GroupOperationException("Membership is already EXITED");
        }
        // Wipe payout order — the schedule needs to be re-set without them.
        m.setPayoutOrder(null);
        m.setStatus(MembershipStatus.EXITED);
        memberships.save(m);
        log.info("Membership removed groupId={} userId={} -> EXITED", groupId, userId);
        return toMembershipResponse(m);
    }

    @Transactional
    public MembershipResponse leave(AuthenticatedUser caller, UUID groupId) {
        Group g = requireGroup(groupId);
        if (g.getCreator().getId().equals(caller.userId())) {
            throw new GroupOperationException(
                    "Group creator cannot leave. Cancel the group instead (not yet implemented in Phase 4).");
        }
        GroupMembership m = memberships.findByGroupIdAndUserId(groupId, caller.userId())
                .orElseThrow(() -> new GroupOperationException("You are not a member of this group"));
        if (m.getStatus() == MembershipStatus.EXITED) {
            throw new GroupOperationException("Already exited");
        }
        m.setPayoutOrder(null);
        m.setStatus(MembershipStatus.EXITED);
        memberships.save(m);
        log.info("Membership self-exited groupId={} userId={} -> EXITED", groupId, caller.userId());
        return toMembershipResponse(m);
    }

    // ------------------------------------------------------------------------
    // Payout order
    // ------------------------------------------------------------------------

    @Transactional
    public PayoutScheduleResponse setPayoutOrder(AuthenticatedUser caller, UUID groupId,
                                                 SetPayoutOrderRequest req) {
        Group g = requireGroup(groupId);
        requireCreator(caller, g);

        if (g.getType() != GroupType.ROTATING) {
            throw new GroupOperationException(
                    "Payout order only applies to ROTATING groups (this group is " + g.getType() + ")");
        }
        if (!LocalDate.now().isBefore(g.getCycleStartDate())) {
            throw new GroupOperationException(
                    "Cannot change payout order on or after cycle start date " + g.getCycleStartDate());
        }

        List<GroupMembership> activeMembers = memberships.findByGroupIdAndStatusIn(
                groupId, List.of(MembershipStatus.ACTIVE));
        if (activeMembers.isEmpty()) {
            throw new GroupOperationException("Group has no ACTIVE members yet");
        }

        // Validate: request covers exactly the set of ACTIVE members, and ordinals are 1..N distinct.
        Set<UUID> activeUserIds = new HashSet<>();
        for (GroupMembership m : activeMembers) activeUserIds.add(m.getUser().getId());

        Set<UUID> requestedUserIds = new HashSet<>();
        Set<Integer> requestedOrdinals = new HashSet<>();
        for (SetPayoutOrderRequest.Slot s : req.slots()) {
            if (!requestedUserIds.add(s.userId())) {
                throw new GroupOperationException("Duplicate userId in payout order: " + s.userId());
            }
            if (!requestedOrdinals.add(s.payoutOrder())) {
                throw new GroupOperationException("Duplicate payoutOrder: " + s.payoutOrder());
            }
        }
        if (!requestedUserIds.equals(activeUserIds)) {
            throw new GroupOperationException(
                    "Payout order must cover exactly the current ACTIVE members "
                            + "(expected " + activeUserIds.size() + " members, got "
                            + requestedUserIds.size() + ")");
        }
        int expectedMax = activeMembers.size();
        for (Integer ord : requestedOrdinals) {
            if (ord < 1 || ord > expectedMax) {
                throw new GroupOperationException(
                        "payoutOrder " + ord + " out of range (must be 1.." + expectedMax + ")");
            }
        }

        // Apply.
        for (GroupMembership m : activeMembers) {
            for (SetPayoutOrderRequest.Slot s : req.slots()) {
                if (m.getUser().getId().equals(s.userId())) {
                    m.setPayoutOrder(s.payoutOrder());
                    break;
                }
            }
        }
        memberships.saveAll(activeMembers);
        log.info("Payout order set groupId={} slots={}", groupId, req.slots().size());

        return computeSchedule(g, activeMembers);
    }

    @Transactional(readOnly = true)
    public PayoutScheduleResponse getSchedule(AuthenticatedUser caller, UUID groupId) {
        Group g = requireGroup(groupId);
        // Same visibility rule as getById: private groups only visible to members.
        if (g.getVisibility() == GroupVisibility.PRIVATE
                && !g.getCreator().getId().equals(caller.userId())
                && !isMember(groupId, caller.userId())) {
            throw new GroupOperationException("Group not found");
        }
        List<GroupMembership> activeMembers = memberships.findByGroupIdAndStatusIn(
                groupId, List.of(MembershipStatus.ACTIVE));
        return computeSchedule(g, activeMembers);
    }

    private PayoutScheduleResponse computeSchedule(Group g, List<GroupMembership> activeMembers) {
        List<GroupMembership> ordered = new ArrayList<>(activeMembers);
        // Members without an assigned slot go to the end (nulls last).
        ordered.sort(Comparator.comparing(GroupMembership::getPayoutOrder,
                Comparator.nullsLast(Comparator.naturalOrder())));

        List<PayoutScheduleResponse.Slot> slots = new ArrayList<>();
        for (GroupMembership m : ordered) {
            if (m.getPayoutOrder() == null) continue;  // unassigned members omitted from schedule
            LocalDate projected = projectedPayoutDate(g, m.getPayoutOrder());
            slots.add(new PayoutScheduleResponse.Slot(
                    m.getPayoutOrder(), m.getUser().getId(), projected));
        }
        return new PayoutScheduleResponse(g.getId(), g.getCycleStartDate(), slots);
    }

    /**
     * Given a group cycle start date + frequency, projects the date on
     * which the Nth payout slot receives their turn. Phase 5 will refine
     * this with holiday shifts and reconciliation windows; for Phase 4
     * we do simple arithmetic on the frequency period.
     */
    private LocalDate projectedPayoutDate(Group g, int payoutOrder) {
        int periodsElapsed = payoutOrder - 1;  // Slot 1 pays out on cycleStartDate itself
        return switch (g.getFrequency()) {
            case DAILY -> g.getCycleStartDate().plusDays(periodsElapsed);
            case WEEKLY -> g.getCycleStartDate().plusWeeks(periodsElapsed);
            case MONTHLY -> g.getCycleStartDate().plusMonths(periodsElapsed);
        };
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private Group requireGroup(UUID groupId) {
        return groups.findById(groupId).orElseThrow(() ->
                new GroupOperationException("Group not found"));
    }

    private void requireCreator(AuthenticatedUser caller, Group g) {
        if (!g.getCreator().getId().equals(caller.userId())) {
            throw new GroupOperationException("Only the group creator can perform this action");
        }
    }

    private boolean isMember(UUID groupId, UUID userId) {
        return memberships.existsByGroupIdAndUserIdAndStatus(groupId, userId, MembershipStatus.ACTIVE);
    }

    // ------------------------------------------------------------------------
    // Mappers
    // ------------------------------------------------------------------------

    private GroupResponse toResponse(Group g, List<GroupMembership> members) {
        List<MembershipResponse> memberDtos = members.stream()
                .map(this::toMembershipResponse)
                .toList();
        return new GroupResponse(
                g.getId(),
                g.getName(),
                g.getType(),
                g.getCreator().getId(),
                g.getContributionAmount(),
                g.getFrequency(),
                g.getCycleStartDate(),
                g.getStatus(),
                g.getVisibility(),
                g.getMinTrustScore(),
                g.isAllowsInternationalContributions(),
                g.getTargetAmount(),
                g.getTargetDate(),
                memberDtos,
                g.getCreatedAt()
        );
    }

    private GroupSummary toSummary(Group g, int memberCount) {
        return new GroupSummary(
                g.getId(),
                g.getName(),
                g.getType(),
                g.getCreator().getId(),
                g.getContributionAmount(),
                g.getFrequency(),
                g.getCycleStartDate(),
                g.getStatus(),
                memberCount
        );
    }

    private MembershipResponse toMembershipResponse(GroupMembership m) {
        return new MembershipResponse(
                m.getId(),
                m.getUser().getId(),
                m.getRole(),
                m.getStatus(),
                m.getPayoutOrder(),
                m.getJoinedAt()
        );
    }
}
