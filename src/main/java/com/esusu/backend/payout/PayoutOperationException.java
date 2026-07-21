package com.esusu.backend.payout;

/**
 * Business rule violation in the payout lifecycle. Mapped to 422 or 404
 * by the global exception handler (using the same suffix-matching
 * convention as {@code GroupOperationException} and
 * {@code ContributionOperationException}).
 */
public class PayoutOperationException extends RuntimeException {
    public PayoutOperationException(String message) {
        super(message);
    }
}
