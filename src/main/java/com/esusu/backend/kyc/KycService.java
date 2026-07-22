package com.esusu.backend.kyc;

import com.esusu.backend.kyc.dto.BvnDetailsMatchRequest;
import com.esusu.backend.kyc.dto.BvnVerifyRequest;
import com.esusu.backend.kyc.dto.KycVerificationResult;
import com.esusu.backend.kyc.dto.NameEnquiryResponse;
import com.esusu.backend.kyc.dto.NinVerifyRequest;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.BankAccount;
import com.esusu.backend.user.BankAccountRepository;
import com.esusu.backend.user.KycTier;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile({"sandbox", "live"})
public class KycService {

    private static final Logger log = LoggerFactory.getLogger(KycService.class);

    /**
     * Synthetic account-holder name returned in place of a real Monnify
     * name-enquiry lookup on the sandbox profile. Deliberately obvious
     * so it can't be mistaken for a real result during a live-fire test.
     */
    private static final String SANDBOX_HOLDER_NAME = "SANDBOX TEST HOLDER";

    private final MonnifyVerificationClient verification;
    private final UserRepository users;
    private final BankAccountRepository bankAccounts;
    private final Environment env;

    public KycService(MonnifyVerificationClient verification,
                      UserRepository users,
                      BankAccountRepository bankAccounts,
                      Environment env) {
        this.verification = verification;
        this.users = users;
        this.bankAccounts = bankAccounts;
        this.env = env;
    }

    /**
     * True iff the {@code sandbox} Spring profile is active. On sandbox
     * the Monnify BVN/NIN endpoints do not accept arbitrary digits —
     * they only match a small closed set of test values Monnify curates.
     * That makes a real demo impossible for a hackathon judge who wants
     * to hit Tier 3 with any valid-shape input, so we short-circuit the
     * verification call and promote directly. Digit-count validation
     * on the request DTOs is unchanged.
     *
     * <p>Live is never short-circuited — real BVN/NIN calls go through
     * Monnify and the ₦60 NIN billing fires as normal.
     */
    private boolean isSandbox() {
        for (String p : env.getActiveProfiles()) {
            if ("sandbox".equalsIgnoreCase(p)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------------
    // Name Enquiry — free, tier-neutral
    // ------------------------------------------------------------------------

    /**
     * Resolves the account holder's name from bank + account number.
     * Deliberately does NOT persist a {@link BankAccount} row here —
     * that happens on tier-promotion calls where account ownership is
     * proven via BVN match. Name enquiry alone is unauthenticated
     * lookup, so callers use it to display "confirm this is you" copy
     * in the UI.
     *
     * <p>Sandbox short-circuit: return a synthetic holder name so the
     * UX flow doesn't get blocked on random test digits Monnify won't
     * recognise. Digit-count validation on the DTO still fires.
     */
    public NameEnquiryResponse nameEnquiry(String accountNumber, String bankCode) {
        if (isSandbox()) {
            log.info("KYC name-enquiry SANDBOX short-circuit acct={} bank={}", accountNumber, bankCode);
            return new NameEnquiryResponse(accountNumber, SANDBOX_HOLDER_NAME, bankCode);
        }
        MonnifyVerificationClient.NameEnquiryEnvelope env = verification.nameEnquiry(accountNumber, bankCode);
        if (!env.requestSuccessful() || env.responseBody() == null
                || env.responseBody().accountName() == null) {
            throw new KycVerificationFailedException(
                    "Bank account name lookup failed: " + env.responseMessage());
        }
        return new NameEnquiryResponse(
                env.responseBody().accountNumber(),
                env.responseBody().accountName(),
                env.responseBody().bankCode());
    }

    // ------------------------------------------------------------------------
    // BVN + Account Name Match  →  Tier 1
    // ------------------------------------------------------------------------

    @Transactional
    public KycVerificationResult verifyBvnWithAccount(AuthenticatedUser caller,
                                                     BvnVerifyRequest req) {
        User u = requireUser(caller.userId());

        if (isSandbox()) {
            log.info("KYC BVN+account SANDBOX short-circuit userId={} bvn={} acct={}",
                    u.getId(), req.bvn(), req.accountNumber());
            u.setBvn(req.bvn());
            promoteIfBelow(u, KycTier.TIER_1);
            upsertBankAccount(u, req.bankCode(), SANDBOX_HOLDER_NAME, req.accountNumber());
            users.save(u);
            return new KycVerificationResult(true, u.getKycTier(),
                    "Sandbox BVN accepted. Account promoted to " + u.getKycTier() + ".");
        }

        MonnifyVerificationClient.BvnAccountMatchEnvelope env;
        try {
            env = verification.bvnAccountMatch(req.bvn(), req.accountNumber(), req.bankCode());
        } catch (MonnifyApiException e) {
            log.warn("BVN match call failed for userId={}: {} ({})",
                    u.getId(), e.getStatus(), e.getMessage());
            throw new KycVerificationFailedException(
                    "Verification service is temporarily unavailable — please try again.");
        }

        if (!env.requestSuccessful() || env.responseBody() == null
                || !"MATCH".equalsIgnoreCase(env.responseBody().matchStatus())) {
            log.info("BVN match rejected for userId={}: {}", u.getId(), env.responseMessage());
            return new KycVerificationResult(false, u.getKycTier(),
                    "BVN does not match the supplied bank account.");
        }

        // Persist the BVN and the verified linked account.
        u.setBvn(req.bvn());
        promoteIfBelow(u, KycTier.TIER_1);

        upsertBankAccount(u, req.bankCode(), env.responseBody().accountName(), req.accountNumber());

        users.save(u);
        return new KycVerificationResult(true, u.getKycTier(),
                "BVN verified. Account promoted to " + u.getKycTier() + ".");
    }

    // ------------------------------------------------------------------------
    // BVN Details Match  →  Tier 2
    // ------------------------------------------------------------------------

    @Transactional
    public KycVerificationResult verifyBvnDetails(AuthenticatedUser caller,
                                                  BvnDetailsMatchRequest req) {
        User u = requireUser(caller.userId());
        if (u.getKycTier().ordinal() < KycTier.TIER_1.ordinal()) {
            throw new KycVerificationFailedException(
                    "Complete BVN + Account verification (Tier 1) before requesting BVN details match.");
        }

        if (isSandbox()) {
            log.info("KYC BVN-details SANDBOX short-circuit userId={} bvn={} firstName={} lastName={}",
                    u.getId(), req.bvn(), req.firstName(), req.lastName());
            promoteIfBelow(u, KycTier.TIER_2);
            users.save(u);
            return new KycVerificationResult(true, u.getKycTier(),
                    "Sandbox BVN details accepted. Account promoted to " + u.getKycTier() + ".");
        }

        MonnifyVerificationClient.BvnDetailsMatchEnvelope env;
        try {
            env = verification.bvnDetailsMatch(req.bvn(), req.firstName(), req.lastName(), req.dateOfBirth());
        } catch (MonnifyApiException e) {
            log.warn("BVN details call failed for userId={}: {} ({})",
                    u.getId(), e.getStatus(), e.getMessage());
            throw new KycVerificationFailedException(
                    "Verification service is temporarily unavailable — please try again.");
        }

        if (!env.requestSuccessful() || env.responseBody() == null
                || !"MATCH".equalsIgnoreCase(env.responseBody().matchStatus())) {
            log.info("BVN details rejected for userId={}: {}", u.getId(), env.responseMessage());
            return new KycVerificationResult(false, u.getKycTier(),
                    "BVN details do not match on record.");
        }
        promoteIfBelow(u, KycTier.TIER_2);
        users.save(u);
        return new KycVerificationResult(true, u.getKycTier(),
                "BVN details verified. Account promoted to " + u.getKycTier() + ".");
    }

    // ------------------------------------------------------------------------
    // NIN Verify  →  Tier 3
    // ------------------------------------------------------------------------

    @Transactional
    public KycVerificationResult verifyNin(AuthenticatedUser caller, NinVerifyRequest req) {
        User u = requireUser(caller.userId());
        if (u.getKycTier().ordinal() < KycTier.TIER_2.ordinal()) {
            throw new KycVerificationFailedException(
                    "Complete BVN details match (Tier 2) before requesting NIN verification.");
        }

        if (isSandbox()) {
            log.info("KYC NIN SANDBOX short-circuit userId={} nin={}", u.getId(), req.nin());
            u.setNin(req.nin());
            promoteIfBelow(u, KycTier.TIER_3);
            users.save(u);
            return new KycVerificationResult(true, u.getKycTier(),
                    "Sandbox NIN accepted. Account promoted to " + u.getKycTier() + ".");
        }

        MonnifyVerificationClient.NinVerifyEnvelope env;
        try {
            env = verification.ninVerify(req.nin());
        } catch (MonnifyApiException e) {
            log.warn("NIN verify call failed for userId={}: {} ({})",
                    u.getId(), e.getStatus(), e.getMessage());
            throw new KycVerificationFailedException(
                    "Verification service is temporarily unavailable — please try again.");
        }

        if (!env.requestSuccessful() || env.responseBody() == null
                || env.responseBody().nin() == null) {
            log.info("NIN verify rejected for userId={}: {}", u.getId(), env.responseMessage());
            return new KycVerificationResult(false, u.getKycTier(),
                    "NIN could not be verified.");
        }
        u.setNin(req.nin());
        promoteIfBelow(u, KycTier.TIER_3);
        users.save(u);
        return new KycVerificationResult(true, u.getKycTier(),
                "NIN verified. Account promoted to " + u.getKycTier() + ".");
    }

    // ------------------------------------------------------------------------

    private User requireUser(UUID id) {
        return users.findById(id).orElseThrow(() ->
                new IllegalStateException("Authenticated user " + id + " missing from DB"));
    }

    private void promoteIfBelow(User u, KycTier target) {
        if (u.getKycTier().ordinal() < target.ordinal()) {
            log.info("KYC promotion userId={} {} -> {}", u.getId(), u.getKycTier(), target);
            u.setKycTier(target);
        }
    }

    private void upsertBankAccount(User u, String bankCode, String accountName, String accountNumber) {
        Optional<BankAccount> existing = bankAccounts
                .findByUserIdAndBankCodeAndAccountNumber(u.getId(), bankCode, accountNumber);
        if (existing.isPresent()) {
            BankAccount ba = existing.get();
            ba.setAccountName(accountName);
            ba.setVerifiedAt(Instant.now());
            bankAccounts.save(ba);
            return;
        }
        BankAccount ba = new BankAccount();
        ba.setUser(u);
        ba.setBankCode(bankCode);
        ba.setBankName("");  // bank name resolved via BanksService in Phase 6
        ba.setAccountNumber(accountNumber);
        ba.setAccountName(accountName);
        ba.setDefault(bankAccounts.findByUserId(u.getId()).isEmpty());  // first added is default
        ba.setVerifiedAt(Instant.now());
        bankAccounts.save(ba);
    }
}