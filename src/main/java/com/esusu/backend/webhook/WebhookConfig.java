package com.esusu.backend.webhook;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Config wiring for the webhook subsystem.
 *
 * <p>Registers {@link WebhookRetryProperties} so
 * {@code esusu.webhook.retry.*} keys in {@code application*.yml} bind.
 * Kept in the domain package so the property owner and its consumer
 * both live in the same folder.
 */
@Configuration
@EnableConfigurationProperties({
        WebhookRetryProperties.class,
        MonnifyIpAllowlistProperties.class
})
public class WebhookConfig {
}
