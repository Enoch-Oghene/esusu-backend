package com.esusu.backend.reconciliation;

/**
 * Which local domain entity a reconciliation finding was raised against.
 * Discriminates the polymorphic {@code entity_id} column — same
 * pattern as {@code ledger_transactions.source_entity_type} and
 * {@code trust_score_events.event_type}.
 */
public enum ReconciliationEntityType {
    CONTRIBUTION,
    PAYOUT,
    LOAN
}
