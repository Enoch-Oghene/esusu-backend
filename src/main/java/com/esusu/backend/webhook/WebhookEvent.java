package com.esusu.backend.webhook;

import com.esusu.backend.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Every webhook Monnify sends us, including invalid ones (§10).
 *
 * <p>Persistence order is critical: the raw payload lands here BEFORE any
 * business logic runs, so we always have a replayable audit trail even
 * if downstream processing crashes.
 *
 * <p>{@code eventReference} is the value we use to detect Monnify retries
 * — typically the {@code transactionReference} or {@code paymentReference}
 * inside the payload. The unique index on {@code (eventType, eventReference)}
 * makes duplicate detection O(1).
 */
@Entity
@Table(name = "webhook_events")
public class WebhookEvent extends BaseEntity {

    /** Monnify event type — e.g. "SUCCESSFUL_TRANSACTION", "SUCCESSFUL_DISBURSEMENT". */
    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    /**
     * The provider's own reference for the underlying event. Used together
     * with {@code eventType} for idempotent duplicate detection. Nullable
     * because malformed / invalid-signature webhooks may not have a
     * parseable reference — those are still persisted for auditing.
     */
    @Column(name = "event_reference", length = 255)
    private String eventReference;

    /** Full JSON payload as received. */
    @Column(name = "raw_payload", nullable = false, columnDefinition = "text")
    private String rawPayload;

    /** Signature/hash header value as received (before validation). */
    @Column(name = "signature", length = 512)
    private String signature;

    @Column(name = "signature_valid", nullable = false)
    private boolean signatureValid = false;

    @Column(name = "source_ip", length = 64)
    private String sourceIp;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_status", nullable = false, length = 32)
    private WebhookProcessingStatus processingStatus = WebhookProcessingStatus.RECEIVED;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "processing_error", length = 2048)
    private String processingError;

    /** Incremented on each retry from the queue. Used to cap retries before dead-lettering. */
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount = 0;

    /**
     * When this row is next eligible for automatic re-drive by the
     * scheduled retry job (Phase 10). Null means "immediately" — a
     * newly-persisted RECEIVED row or a row whose backoff timer has been
     * cleared by admin re-drive. On a FAILED transition, the processor
     * sets this to {@code now() + backoff(attemptCount)} so persistent
     * failures rest between attempts and don't burn through the cap
     * in seconds.
     */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }

    public String getEventReference() { return eventReference; }
    public void setEventReference(String eventReference) { this.eventReference = eventReference; }

    public String getRawPayload() { return rawPayload; }
    public void setRawPayload(String rawPayload) { this.rawPayload = rawPayload; }

    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }

    public boolean isSignatureValid() { return signatureValid; }
    public void setSignatureValid(boolean signatureValid) { this.signatureValid = signatureValid; }

    public String getSourceIp() { return sourceIp; }
    public void setSourceIp(String sourceIp) { this.sourceIp = sourceIp; }

    public WebhookProcessingStatus getProcessingStatus() { return processingStatus; }
    public void setProcessingStatus(WebhookProcessingStatus processingStatus) { this.processingStatus = processingStatus; }

    public Instant getProcessedAt() { return processedAt; }
    public void setProcessedAt(Instant processedAt) { this.processedAt = processedAt; }

    public String getProcessingError() { return processingError; }
    public void setProcessingError(String processingError) { this.processingError = processingError; }

    public int getAttemptCount() { return attemptCount; }
    public void setAttemptCount(int attemptCount) { this.attemptCount = attemptCount; }

    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public void setNextAttemptAt(Instant nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }
}
