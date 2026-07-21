package com.esusu.backend.webhook;

/**
 * Lifecycle for an inbound webhook event (§10).
 *
 * <p>Every incoming webhook is persisted to {@code webhook_events} in
 * {@link #RECEIVED} state BEFORE any business logic runs, so we always
 * have a replayable audit trail. Processing moves it through
 * {@link #QUEUED} → {@link #PROCESSED} on the happy path, or
 * {@link #DUPLICATE} / {@link #FAILED} / {@link #INVALID_SIGNATURE}
 * on failure paths.
 *
 * <p>Phase 10 adds {@link #DEAD_LETTER} — a row that exhausted its
 * {@code attempt_count} cap while stuck in {@link #FAILED}. Dead-lettered
 * rows are terminal for the automated retry job and require either
 * admin re-drive (which resets attempt_count) or manual reconciliation.
 */
public enum WebhookProcessingStatus {
    RECEIVED,
    QUEUED,
    PROCESSED,
    DUPLICATE,
    INVALID_SIGNATURE,
    FAILED,
    DEAD_LETTER
}
