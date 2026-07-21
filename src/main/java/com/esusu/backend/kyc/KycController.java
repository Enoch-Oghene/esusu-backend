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
     */
    @PostMapping("/bvn-verify")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public KycVerificationResult bvnVerify(@AuthenticationPrincipal AuthenticatedUser principal,
                                           @Valid @RequestBody BvnVerifyRequest req) {
        return kyc.verifyBvnWithAccount(principal, req);
    }

    /**
     * BVN Details Match — Tier 1 → Tier 2.
     */
    @PostMapping("/bvn-details-match")
    @PreAuthorize("hasAuthority('KYC_TIER_1')")
    public KycVerificationResult bvnDetailsMatch(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @Valid @RequestBody BvnDetailsMatchRequest req) {
        return kyc.verifyBvnDetails(principal, req);
    }

    /**
     * NIN Verification — Tier 2 → Tier 3.
     */
    @PostMapping("/nin-verify")
    @PreAuthorize("hasAuthority('KYC_TIER_2')")
    public KycVerificationResult ninVerify(@AuthenticationPrincipal AuthenticatedUser principal,
                                           @Valid @RequestBody NinVerifyRequest req) {
        return kyc.verifyNin(principal, req);
    }
}
