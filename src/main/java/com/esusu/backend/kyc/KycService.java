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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile({"sandbox", "live"})
public class KycService {

    private static final Logger log = LoggerFactory.getLogger(KycService.class);

    private final MonnifyVerificationClient verification;
    private final UserRepository users;
    private final BankAccountRepository bankAccounts;

    public KycService(MonnifyVerificationClient verification,
                      UserRepository users,
                      BankAccountRepository bankAccounts) {
        this.verification = verification;
        this.users = users;
        this.bankAccounts = bankAccounts;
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
     */
    public NameEnquiryResponse nameEnquiry(String accountNumber, String bankCode) {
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
