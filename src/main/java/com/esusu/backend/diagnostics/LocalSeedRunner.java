package com.esusu.backend.diagnostics;

import com.esusu.backend.contribution.Contribution;
import com.esusu.backend.contribution.ContributionRepository;
import com.esusu.backend.contribution.ContributionStatus;
import com.esusu.backend.contribution.PaymentMethod;
import com.esusu.backend.group.Group;
import com.esusu.backend.group.GroupFrequency;
import com.esusu.backend.group.GroupMembership;
import com.esusu.backend.group.GroupMembershipRepository;
import com.esusu.backend.group.GroupRepository;
import com.esusu.backend.group.GroupStatus;
import com.esusu.backend.group.GroupType;
import com.esusu.backend.group.GroupVisibility;
import com.esusu.backend.group.MembershipRole;
import com.esusu.backend.group.MembershipStatus;
import com.esusu.backend.payout.Payout;
import com.esusu.backend.payout.PayoutMethod;
import com.esusu.backend.payout.PayoutRepository;
import com.esusu.backend.payout.PayoutStatus;
import com.esusu.backend.user.KycTier;
import com.esusu.backend.user.Role;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.esusu.backend.user.UserStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;


@Component
@Profile("local")
public class LocalSeedRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalSeedRunner.class);

    private static final String SEED_MARKER_PHONE = "+2348010000001";
    private static final String SEED_PASSWORD = "Password123!";

    private final UserRepository users;
    private final GroupRepository groups;
    private final GroupMembershipRepository memberships;
    private final ContributionRepository contributions;
    private final PayoutRepository payouts;
    private final PasswordEncoder passwordEncoder;

    public LocalSeedRunner(UserRepository users,
                           GroupRepository groups,
                           GroupMembershipRepository memberships,
                           ContributionRepository contributions,
                           PayoutRepository payouts,
                           PasswordEncoder passwordEncoder) {
        this.users = users;
        this.groups = groups;
        this.memberships = memberships;
        this.contributions = contributions;
        this.payouts = payouts;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (users.existsByPhone(SEED_MARKER_PHONE)) {
            log.info("[LocalSeed] Seed data already present, skipping.");
            return;
        }

        // ---- Users -----------------------------------------------------
        // Alice — Tier 3 (loans-eligible), ADMIN. First test user.
        User alice = seedUser("+2348010000001", "alice@dev.local",
                KycTier.TIER_3, Role.ADMIN);
        // Bob — Tier 2 (creates groups, no loans yet).
        User bob = seedUser("+2348010000002", "bob@dev.local",
                KycTier.TIER_2, Role.USER);
        // Carol — Tier 1 (basic contributor).
        User carol = seedUser("+2348010000003", "carol@dev.local",
                KycTier.TIER_1, Role.USER);

        // ---- Group ----------------------------------------------------
        // Alice creates a monthly ROTATING group of ₦5,000. Bob & Carol join.
        Group group = new Group();
        group.setName("Dev Rotating Circle");
        group.setType(GroupType.ROTATING);
        group.setCreator(alice);
        group.setContributionAmount(new BigDecimal("5000.00"));
        group.setFrequency(GroupFrequency.MONTHLY);
        group.setCycleStartDate(LocalDate.now().minusMonths(1));
        group.setStatus(GroupStatus.ACTIVE);
        group.setVisibility(GroupVisibility.PUBLIC);
        group.setMinTrustScore(0);
        groups.save(group);

        // ---- Memberships ---------------------------------------------
        // Alice creator+admin at payout order 1, Bob member at 2, Carol at 3.
        seedMembership(group, alice, MembershipRole.ADMIN, 1);
        seedMembership(group, bob, MembershipRole.MEMBER, 2);
        seedMembership(group, carol, MembershipRole.MEMBER, 3);

        // ---- Contributions -------------------------------------------
        // Two cycles' worth: prior cycle (all PAID — feeds a completed
        // payout below), current cycle (Alice PAID, Bob PENDING, Carol LATE).
        // This is a plausible mid-cycle state you'd see 24h into a due day.
        LocalDate priorDue = LocalDate.now().minusMonths(1);
        LocalDate currentDue = LocalDate.now();

        seedContribution(group, alice, priorDue, ContributionStatus.PAID);
        seedContribution(group, bob,   priorDue, ContributionStatus.PAID);
        seedContribution(group, carol, priorDue, ContributionStatus.PAID);

        seedContribution(group, alice, currentDue, ContributionStatus.PAID);
        seedContribution(group, bob,   currentDue, ContributionStatus.PENDING);
        seedContribution(group, carol, currentDue, ContributionStatus.LATE);

        // ---- Payout ---------------------------------------------------
        // Prior cycle completed → Alice (payout order 1) received. Uses
        // PAYCODE (cash pickup) because seeded users have no linked
        // BankAccount rows — this matches PayoutService.generateSchedule's
        // real behavior for unbanked recipients (spec §6) and satisfies
        // the payouts_destination_required_for_transfer CHECK constraint
        // in V5 (method='PAYCODE' OR destination_account_id IS NOT NULL).
        Payout completedPayout = new Payout();
        completedPayout.setGroup(group);
        completedPayout.setRecipientUser(alice);
        completedPayout.setAmount(group.getContributionAmount()
                .multiply(BigDecimal.valueOf(3)));  // 3 members' contributions
        completedPayout.setScheduledDate(priorDue);
        completedPayout.setExecutedAt(Instant.now().minusSeconds(3600));
        completedPayout.setStatus(PayoutStatus.COMPLETED);
        completedPayout.setMethod(PayoutMethod.PAYCODE);
        // Fake 12-char paycode matching the LocalMonnifyDisbursementClient
        // stub's shape (prefix "PC" + 10 digits) so a grep across seeded
        // + on-demand payouts finds both. Deterministic per due-date so
        // idempotent re-runs of the seed produce the same value.
        long tail = Math.abs((long) priorDue.hashCode()) % 10_000_000_000L;
        completedPayout.setPaycode(String.format("PC%010d", tail));
        payouts.save(completedPayout);

        log.info("[LocalSeed] Seeded 3 users: alice={} bob={} carol={}",
                alice.getId(), bob.getId(), carol.getId());
        log.info("[LocalSeed] Seeded 1 group={} name='{}' with {} members, {} contributions, {} payouts",
                group.getId(), group.getName(), 3, 6, 1);
        log.info("[LocalSeed] All seeded passwords: '{}' — DO NOT USE IN SANDBOX/LIVE.",
                SEED_PASSWORD);
        log.info("[LocalSeed] Try: POST /api/v1/auth/login  {{ phone:'{}', password:'{}' }} then hit /actuator/prometheus",
                alice.getPhone(), SEED_PASSWORD);
    }

    private User seedUser(String phone, String email, KycTier tier, Role role) {
        User u = new User();
        u.setPhone(phone);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode(SEED_PASSWORD));
        u.setKycTier(tier);
        u.setRole(role);
        u.setVerified(true);           // skip the OTP dance
        u.setStatus(UserStatus.ACTIVE);
        return users.save(u);
    }

    private void seedMembership(Group g, User u, MembershipRole role, int payoutOrder) {
        GroupMembership m = new GroupMembership();
        m.setGroup(g);
        m.setUser(u);
        m.setRole(role);
        m.setPayoutOrder(payoutOrder);
        m.setStatus(MembershipStatus.ACTIVE);
        m.setJoinedAt(Instant.now().minusSeconds(60L * 60 * 24 * 30));  // ~30d ago
        memberships.save(m);
    }

    private void seedContribution(Group g, User u, LocalDate dueDate, ContributionStatus status) {
        Contribution c = new Contribution();
        c.setGroup(g);
        c.setUser(u);
        c.setAmount(g.getContributionAmount());
        c.setDueDate(dueDate);
        c.setStatus(status);
        c.setPaymentMethod(PaymentMethod.CHECKOUT);
        if (status == ContributionStatus.PAID) {
            c.setPaidAt(dueDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().plusSeconds(3600));
            c.setMonnifyTransactionReference("LOCAL-TXN-seed-" + u.getId().toString().substring(0, 8)
                    + "-" + dueDate);
        }
        contributions.save(c);
    }
}
