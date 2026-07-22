package com.esusu.backend.offlinepayin;

public enum OfflinePaymentTokenStatus {
    /** Issued, not yet used. */
    PENDING,
    /** Agent completed the collection — webhook confirmed. */
    CONSUMED,
    /** Past the expiry date without being used. */
    EXPIRED,
    /** Explicitly cancelled by the issuer. */
    CANCELLED
}
