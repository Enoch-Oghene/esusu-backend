package com.esusu.backend.webhook;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * JPA repository for {@link WebhookEvent}.
 *
 * <p>Phase 9 access paths:
 * <ul>
 *   <li>{@link #findFirstByEventTypeAndEventReferenceAndSignatureValidTrueOrderByCreatedAtAsc}
 *       — duplicate-delivery detection. A subsequent valid webhook with
 *       the same (type, reference) is marked {@code DUPLICATE} rather
 *       than reprocessed. Using the ordered-first flavor gives us the
 *       original row's UUID to record in the duplicate's
 *       {@code processing_error} column.</li>
 *   <li>{@link #findByProcessingStatus} — bounded scan for admin / re-drive
 *       tooling (e.g. list all FAILED rows for manual retry).</li>
 * </ul>
 *
 * <p>Phase 10 access paths:
 * <ul>
 *   <li>{@link #findRetryable} — the scheduled retry job's input.
 *       Returns RECEIVED or FAILED rows whose {@code next_attempt_at}
 *       has arrived (null = "eligible immediately") and whose
 *       {@code attempt_count} is below the cap. Covered by
 *       {@code webhook_events_retry_idx}.</li>
 * </ul>
 */
@Repository
public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    /**
     * Returns the earliest existing {@code (event_type, event_reference)}
     * row that was accepted (signature valid). Used to differentiate a
     * fresh delivery from a Monnify retry.
     *
     * <p>Note the {@code SignatureValidTrue} clause — rows persisted with
     * {@code signature_valid=false} (INVALID_SIGNATURE bucket) are
     * deliberately ignored here so that a spoofed webhook cannot pollute
     * the duplicate check for a legitimate one that arrives afterward.
     */
    Optional<WebhookEvent> findFirstByEventTypeAndEventReferenceAndSignatureValidTrueOrderByCreatedAtAsc(
            String eventType, String eventReference);

    List<WebhookEvent> findByProcessingStatus(WebhookProcessingStatus status);

    /**
     * Retry candidates for the Phase 10 scheduled re-drive job.
     *
     * <p>A row is retryable when:
     * <ul>
     *   <li>It is stuck in RECEIVED (ingest committed but the async
     *       processor never ran, e.g. JVM crash between commit and
     *       dispatch) OR sitting FAILED (handler threw).</li>
     *   <li>{@code next_attempt_at} has arrived — either explicitly
     *       ({@code next_attempt_at <= now}) or implicitly
     *       ({@code next_attempt_at IS NULL}, meaning "no backoff set,
     *       eligible immediately").</li>
     *   <li>{@code attempt_count < cap} — otherwise it should be
     *       dead-lettered rather than re-driven.</li>
     * </ul>
     *
     * <p>Ordered by created_at ASC so the oldest stuck rows are
     * processed first (fair queueing).
     */
    @Query("""
           SELECT w FROM WebhookEvent w
           WHERE w.processingStatus IN (
                 com.esusu.backend.webhook.WebhookProcessingStatus.RECEIVED,
                 com.esusu.backend.webhook.WebhookProcessingStatus.FAILED)
             AND (w.nextAttemptAt IS NULL OR w.nextAttemptAt <= :now)
             AND w.attemptCount < :cap
           ORDER BY w.createdAt ASC
           """)
    List<WebhookEvent> findRetryable(@Param("now") Instant now,
                                     @Param("cap") int attemptCap,
                                     Pageable pageable);

    /**
     * Rows that have exhausted their retry budget — used by the retry
     * job to transition them to DEAD_LETTER. Same filter as
     * {@link #findRetryable} but attempt_count >= cap.
     */
    @Query("""
           SELECT w FROM WebhookEvent w
           WHERE w.processingStatus IN (
                 com.esusu.backend.webhook.WebhookProcessingStatus.RECEIVED,
                 com.esusu.backend.webhook.WebhookProcessingStatus.FAILED)
             AND w.attemptCount >= :cap
           ORDER BY w.createdAt ASC
           """)
    List<WebhookEvent> findExhausted(@Param("cap") int attemptCap, Pageable pageable);
}
