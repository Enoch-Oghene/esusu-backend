package com.esusu.backend.savedcard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body for {@code POST /api/v1/saved-cards}. The frontend gets these
 * fields from the Monnify checkout SDK's {@code onComplete} callback
 * (the SDK returns {@code cardDetails.cardToken}, {@code cardDetails.last4},
 * etc. after a successful CHECKOUT contribution) and forwards them here.
 * We don't independently verify against Monnify — the token is only
 * useful for charging via Monnify, so a bad token surfaces on first
 * use and can be cleaned up then.
 */
public record CreateSavedCardRequest(

        @NotBlank
        @Pattern(regexp = "MNFY_[A-Fa-f0-9]{32}",
                 message = "Card token doesn't match Monnify's MNFY_<32hex> shape")
        String monnifyCardToken,

        @NotBlank
        @Pattern(regexp = "\\d{4}", message = "last4 must be 4 digits")
        String last4,

        @Size(max = 32)
        String cardType,

        @Size(max = 100)
        String bankName,

        @Size(max = 100)
        String holderName,

        @Pattern(regexp = "^$|^\\d{2}$", message = "Expiry month must be 2 digits")
        String expMonth,

        @Pattern(regexp = "^$|^\\d{4}$", message = "Expiry year must be 4 digits")
        String expYear,

        String sourceTransactionReference,

        boolean setAsDefault
) {
}
