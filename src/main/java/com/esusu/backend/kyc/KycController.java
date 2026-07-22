package com.esusu.backend.kyc;

import com.esusu.backend.kyc.dto.BvnDetailsMatchRequest;
import com.esusu.backend.kyc.dto.BvnVerifyRequest;
import com.esusu.backend.kyc.dto.KycVerificationResult;
import com.esusu.backend.kyc.dto.NameEnquiryRequest;
import com.esusu.backend.kyc.dto.NameEnquiryResponse;
import com.esusu.backend.kyc.dto.NinVerifyRequest;
import com.esusu.backend.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * KYC ladder endpoints. Every endpoint is gated at {@code KYC_TIER_0}
 * (authenticated user of any tier) — NOT at the "prerequisite tier" for
 * the promotion, because the JWT snapshots the tier at token-issue time
 * (see {@link AuthenticatedUser}) and the token in the caller's browser
 * is stale for the duration of the KYC session:
 *
 * <ol>
 *   <li>User logs in with Tier 0 → JWT carries {@code KYC_TIER_0}
 *   <li>User calls {@code /bvn-verify} → DB promoted to Tier 1, JWT unchanged
 *   <li>User calls {@code /bvn-details-match} → JWT still says Tier 0
 *   <li>If we gate at {@code KYC_TIER_1} here, this call 403s even though
 *       the DB has the user at Tier 1
 * </ol>
 *
 * <p>Correct ordering IS still enforced — by {@code KycService}, which
 * reads the tier from a live DB fetch (see {@code verifyBvnDetails} /
 * {@code verifyNin}, each of which throws {@link KycVerificationFailedException}
 * with a clear message if the caller's actual (not JWT-snapshotted) tier
 * is below the required prerequisite). The service-layer check is the
 * correct one; the controller-layer check that used to live here was a
 * duplicate that introduced a bug.
 *
 * <p>Security is unaffected: authentication is still required, the
 * caller can still only KYC themselves (service uses {@code caller.userId()}),
 * and the tier-ordering guarantee is preserved — just moved to where it
 * can be evaluated against fresh state.
 */
@RestController
@RequestMapping("/api/v1/kyc")
@Profile({"sandbox", "live"})
public class KycController {

    private final KycService kyc;

    public KycController(KycService kyc) {
        this.kyc = kyc;
    }

    /**
     * Free lookup — any authenticated user (Tier 0+).
     */
    @PostMapping("/name-enquiry")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public NameEnquiryResponse nameEnquiry(@Valid @RequestBody NameEnquiryRequest req) {
        return kyc.nameEnquiry(req.accountNumber(), req.bankCode());
    }

    /**
     * BVN + Account Name Match — Tier 0 → Tier 1.
     * Gate: {@code KYC_TIER_0} (any authenticated user).
     * Service enforces "already at target or below" via {@code promoteIfBelow}.
     */
    @PostMapping("/bvn-verify")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public KycVerificationResult bvnVerify(@AuthenticationPrincipal AuthenticatedUser principal,
                                           @Valid @RequestBody BvnVerifyRequest req) {
        return kyc.verifyBvnWithAccount(principal, req);
    }

    /**
     * BVN Details Match — Tier 1 → Tier 2.
     * Gate: {@code KYC_TIER_0} (any authenticated user); the "must be
     * Tier 1 first" precondition is enforced by {@code KycService.verifyBvnDetails}
     * reading the tier from a fresh DB fetch, so the check works even
     * when the caller's JWT still snapshots the pre-promotion tier.
     */
    @PostMapping("/bvn-details-match")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public KycVerificationResult bvnDetailsMatch(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @Valid @RequestBody BvnDetailsMatchRequest req) {
        return kyc.verifyBvnDetails(principal, req);
    }

    /**
     * NIN Verification — Tier 2 → Tier 3.
     * Gate: {@code KYC_TIER_0} (any authenticated user); the "must be
     * Tier 2 first" precondition is enforced by {@code KycService.verifyNin}
     * reading the tier from a fresh DB fetch — same rationale as above.
     */
    @PostMapping("/nin-verify")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public KycVerificationResult ninVerify(@AuthenticationPrincipal AuthenticatedUser principal,
                                           @Valid @RequestBody NinVerifyRequest req) {
        return kyc.verifyNin(principal, req);
    }
}