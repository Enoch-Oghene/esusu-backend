package com.esusu.backend.savedcard;

import com.esusu.backend.savedcard.dto.CreateSavedCardRequest;
import com.esusu.backend.savedcard.dto.SavedCardResponse;
import com.esusu.backend.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Saved-card endpoints. Members manage their own tokenized cards.
 * Creating requires TIER_1 (card is used to pay real money);
 * read/delete require TIER_0 with service-layer owner checks.
 */
@RestController
@RequestMapping("/api/v1/saved-cards")
@Profile("!test")
public class SavedCardController {

    private final SavedCardService cards;

    public SavedCardController(SavedCardService cards) {
        this.cards = cards;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<SavedCardResponse> save(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody CreateSavedCardRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cards.save(caller, req));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public List<SavedCardResponse> listMine(
            @AuthenticationPrincipal AuthenticatedUser caller) {
        return cards.listMine(caller);
    }

    @PostMapping("/{cardId}/set-default")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public SavedCardResponse setDefault(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID cardId) {
        return cards.setDefault(caller, cardId);
    }

    @DeleteMapping("/{cardId}")
    @PreAuthorize("hasAuthority('KYC_TIER_0')")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID cardId) {
        cards.delete(caller, cardId);
        return ResponseEntity.noContent().build();
    }
}
