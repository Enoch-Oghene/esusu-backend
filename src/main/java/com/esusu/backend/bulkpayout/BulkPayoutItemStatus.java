package com.esusu.backend.bulkpayout;

/** Per-recipient row status. Maps to Monnify's transaction-level state. */
public enum BulkPayoutItemStatus {
    PENDING,
    SUCCESS,
    FAILED
}
