package com.esusu.backend.contribution;

import com.esusu.backend.contribution.dto.ContributionResponse;
import com.esusu.backend.contribution.dto.CreateContributionRequest;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/v1")
@Profile("!test")
public class ContributionController {

    private final ContributionService contributions;

    public ContributionController(ContributionService contributions) {
        this.contributions = contributions;
    }

    @PostMapping("/groups/{groupId}/contributions")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<ContributionResponse> create(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @Valid @RequestBody CreateContributionRequest req) {
        ContributionResponse resp = contributions.create(caller, groupId, req);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @GetMapping("/groups/{groupId}/contributions")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<ContributionResponse> listByGroup(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID groupId,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return contributions.listByGroup(caller, groupId, pageable);
    }

    @GetMapping("/contributions/{contributionId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ContributionResponse getById(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID contributionId) {
        return contributions.getById(caller, contributionId);
    }

    @GetMapping("/users/me/contributions")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public Page<ContributionResponse> listMine(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return contributions.listByCaller(caller, pageable);
    }
}
