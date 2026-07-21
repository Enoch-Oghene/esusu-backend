package com.esusu.backend.webhook;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Async wrapper around {@link WebhookProcessorTx}. Kept as a separate
 * bean so Spring's CGLIB proxy sits between the caller
 * ({@link WebhookIngestionService}) and the {@code @Async} method — a
 * same-bean call would bypass the proxy and run synchronously (Phase 8
 * handoff bug pattern #10).
 *
 * <p>The transactional work lives on {@link WebhookProcessorTx} for the
 * same proxy reason: {@code @Transactional} is also proxy-based, and if
 * we tried to call a {@code @Transactional} method on {@code this} from
 * within an {@code @Async} method on the same bean, the tx wouldn't
 * open.
 *
 * <p>This class is the swap seam for RabbitMQ: replace this method's
 * body with a {@code rabbitTemplate.convertAndSend(webhookEventId)}
 * call, add a {@code @RabbitListener} that invokes
 * {@link WebhookProcessorTx#processSync} on the consumer side, and
 * upstream code doesn't change. Mirrors the pattern used by Phase 8's
 * {@code NotificationService.dispatchAsync}.
 */
@Service
@Profile({"sandbox", "live"})
public class MonnifyWebhookProcessor {

    private static final Logger log = LoggerFactory.getLogger(MonnifyWebhookProcessor.class);

    private final WebhookProcessorTx tx;

    public MonnifyWebhookProcessor(WebhookProcessorTx tx) {
        this.tx = tx;
    }

    /**
     * Runs the handler on Spring's default {@code TaskExecutor}. Failures
     * from the handler are caught and recorded in a fresh transaction
     * via {@link WebhookProcessorTx#recordFailure} so the error message
     * survives the handler-tx rollback.
     */
    @Async
    public void process(UUID webhookEventId) {
        try {
            tx.processSync(webhookEventId);
        } catch (Exception e) {
            log.error("Webhook {} handler threw: {}", webhookEventId, e.getMessage());
            try {
                tx.recordFailure(webhookEventId, e.getMessage());
            } catch (Exception nested) {
                // Truly nothing left to do — the row stays in RECEIVED,
                // admin re-drive will find it.
                log.error("Webhook {} recordFailure also failed: {}",
                        webhookEventId, nested.getMessage());
            }
        }
    }
}
