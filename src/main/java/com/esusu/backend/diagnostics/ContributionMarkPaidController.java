package com.esusu.backend.diagnostics;

import com.esusu.backend.contribution.ContributionService;
import com.esusu.backend.contribution.dto.ContributionResponse;
import com.esusu.backend.security.AuthenticatedUser;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/v1/diagnostics/contributions")
@Profile("sandbox")
public class ContributionMarkPaidController {

    private static final Logger log = LoggerFactory.getLogger(ContributionMarkPaidController.class);

    private final ContributionService contributions;

    public ContributionMarkPaidController(ContributionService contributions) {
        this.contributions = contributions;
    }

    @PostMapping("/{contributionId}/mark-paid")
    public ContributionResponse markPaid(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID contributionId) {
        log.warn("SANDBOX_BYPASS contribution_mark_paid contributionId={} caller={} - never use in live",
                contributionId, caller.userId());
        return contributions.markPaid(contributionId);
    }
}
