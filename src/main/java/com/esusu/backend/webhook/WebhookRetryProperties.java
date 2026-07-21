package com.esusu.backend.webhook;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Config-bound retry knobs for the Phase 10 webhook re-drive job.
 *
 * <p>Bindings (default in {@code application.yml}, overridable per profile):
 * <pre>
 *   esusu.webhook.retry.attempt-cap: 5
 *   esusu.webhook.retry.scheduler-interval: PT15S
 *   esusu.webhook.retry.backoffs: [PT60S, PT5M, PT30M, PT2H, PT12H]
 * </pre>
 *
 * <p>The i-th entry of {@code backoffs} is the delay applied to a row that
 * has just failed for the i-th time (1-indexed): first failure waits
 * {@code backoffs[0]} before the next attempt, second failure waits
 * {@code backoffs[1]}, and so on. If more failures occur than the list has
 * entries, the last value is reused. Reaching {@code attemptCap} skips
 * scheduling entirely — the row transitions to DEAD_LETTER.
 *
 * <p>Sandbox tuning trades production-appropriate 12-hour worst-case
 * delays for smoke-test-friendly seconds so the retry loop can be
 * observed in one test run. Live profile restores the long delays via
 * {@code application-live.yml.example}.
 */
@ConfigurationProperties(prefix = "esusu.webhook.retry")
public record WebhookRetryProperties(
        /** Maximum number of handler invocations before a row goes DEAD_LETTER. */
        int attemptCap,
        /** How often the retry scheduler wakes up to look for candidates. */
        Duration schedulerInterval,
        /** Per-attempt backoffs; see class-level Javadoc. */
        List<Duration> backoffs
) {

    /** Fallback defaults if a profile doesn't override them. */
    public WebhookRetryProperties {
        if (attemptCap <= 0) attemptCap = 5;
        if (schedulerInterval == null) schedulerInterval = Duration.ofSeconds(60);
        if (backoffs == null || backoffs.isEmpty()) {
            backoffs = List.of(
                    Duration.ofMinutes(1),
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(30),
                    Duration.ofHours(2),
                    Duration.ofHours(12));
        }
    }

    /**
     * Returns the {@link Instant} at which a row should next become
     * eligible for automatic re-drive, given its post-failure attempt
     * count. {@code attemptCountAfterFailure=1} maps to
     * {@code backoffs[0]} (first failure); {@code attemptCountAfterFailure=2}
     * maps to {@code backoffs[1]}; etc. Clamped to the last backoff.
     */
    public Instant nextAttemptAfterFailure(int attemptCountAfterFailure, Instant now) {
        if (backoffs.isEmpty()) return now;
        int index = Math.max(0, Math.min(attemptCountAfterFailure - 1, backoffs.size() - 1));
        return now.plus(backoffs.get(index));
    }
}
