package com.esusu.backend.invoice;

/**
 * Lifecycle states of a group invoice.
 *
 * <p>Happy path:  PENDING → PAID
 * <br>Sad paths:  PENDING → EXPIRED (past expiryDate, no payment) or
 *                 PENDING → CANCELLED (admin cancelled) or
 *                 (couldn't create at Monnify) → FAILED
 */
public enum InvoiceStatus {
    PENDING,
    PAID,
    EXPIRED,
    CANCELLED,
    FAILED
}
