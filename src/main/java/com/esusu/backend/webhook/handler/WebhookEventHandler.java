package com.esusu.backend.webhook.handler;

import com.esusu.backend.webhook.WebhookEvent;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Handler for one Monnify webhook event type.
 *
 * <p>One bean per event type in the router registry (see
 * {@code MonnifyWebhookProcessor}). Handlers are looked up by
 * {@link #eventType()}; unknown types fall through to a log-only path
 * managed by the processor itself.
 *
 * <p>Handlers receive the already-persisted {@link WebhookEvent} row
 * plus the parsed JSON payload. They must be idempotent — the caller
 * has already checked the (type, reference) uniqueness index for
 * duplicate deliveries, but a handler that alters domain state should
 * additionally guard against being invoked twice on the same underlying
 * business entity (e.g. calling {@code contributionService.markPaid()}
 * on an already-PAID row is expected to be a no-op).
 *
 * <p>On failure a handler should throw an unchecked exception with a
 * concise message; the processor converts it into
 * {@code processing_status=FAILED} with the message on the row.
 */
public interface WebhookEventHandler {

    /**
     * @return the Monnify event type string this handler consumes
     *         (e.g. {@code "SUCCESSFUL_TRANSACTION"})
     */
    String eventType();

    /**
     * @param event the persisted webhook_events row for this delivery
     * @param eventData the {@code eventData} object from the parsed payload;
     *                  Monnify wraps the actual transaction detail under
     *                  this key. Guaranteed non-null (caller supplies an
     *                  empty node if the payload was malformed).
     */
    void handle(WebhookEvent event, JsonNode eventData);
}
