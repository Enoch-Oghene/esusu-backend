package com.esusu.backend.diagnostics;

import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.KycTier;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/diagnostics")
@Profile("sandbox")
public class KycTierBumpController {

    private static final Logger log = LoggerFactory.getLogger(KycTierBumpController.class);

    private final UserRepository users;

    public KycTierBumpController(UserRepository users) {
        this.users = users;
    }

    public record SetTierRequest(@NotNull KycTier tier) {
    }

    public record SetTierResponse(String phone, KycTier oldTier, KycTier newTier) {
    }

    @PostMapping("/set-kyc-tier")
    @Transactional
    public SetTierResponse setTier(@AuthenticationPrincipal AuthenticatedUser caller,
                                   @RequestBody SetTierRequest req) {
        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));
        KycTier previous = u.getKycTier();
        u.setKycTier(req.tier());
        users.save(u);
        log.warn("SANDBOX_BYPASS kyc_tier_set phone={} from={} to={} - never use in live",
                u.getPhone(), previous, req.tier());
        return new SetTierResponse(u.getPhone(), previous, req.tier());
    }
}
