package com.esusu.backend.security.ratelimit;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.BucketProxy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.codec.ByteArrayCodec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Bucket4j-Redis wrapper (Phase 11 §13). Provides sliding-window rate
 * limits keyed by any string (IP, phone, whatever). Redis-backed so
 * limits persist across app restarts and are shared across the cluster.
 *
 * <p>Uses a fresh Lettuce client rather than sharing the Spring Data
 * Redis {@code RedisTemplate}'s connection factory because Bucket4j's
 * {@link LettuceBasedProxyManager} wants its own {@link RedisClient} —
 * fighting the two connection pools would just be ceremony. Redis
 * connection details are read from Spring's own {@link RedisProperties}
 * so there's one source of truth.
 *
 * <p><b>Keys:</b> namespaced under {@code esusu:rl:} so they don't
 * collide with other Redis usage (Monnify token cache, refresh
 * whitelist, etc.).
 *
 * <p>Profile-excluded from {@code test} — the context-loads test doesn't
 * touch Redis.
 */
@Service
@EnableConfigurationProperties(RateLimitProperties.class)
@Profile("!test")
public class RateLimitService implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);

    private static final String KEY_PREFIX_WEBHOOK = "esusu:rl:webhook:";
    private static final String KEY_PREFIX_AUTH    = "esusu:rl:auth:";

    private final RateLimitProperties props;
    private final RedisClient redisClient;
    private final ProxyManager<byte[]> proxyManager;

    public RateLimitService(RateLimitProperties props, RedisProperties springRedisProps) {
        this.props = props;
        this.redisClient = RedisClient.create(RedisURI.builder()
                .withHost(springRedisProps.getHost())
                .withPort(springRedisProps.getPort())
                .build());
        this.proxyManager = LettuceBasedProxyManager
                .builderFor(redisClient.connect(ByteArrayCodec.INSTANCE))
                .build();
    }

    /**
     * Phase 13: log the effective rate-limit config once at boot. Phase 11
     * spent a diagnostic round on "is the filter even running" - having
     * the effective config land in the startup log removes that ambiguity
     * for ops on future incidents.
     */
    @jakarta.annotation.PostConstruct
    void logEffectiveConfig() {
        if (!props.enabled()) {
            log.info("[RateLimit] DISABLED (esusu.rate-limit.enabled=false)");
            return;
        }
        log.info("[RateLimit] ENABLED webhook={}req/{}s auth={}req/{}s",
                props.webhook().capacity(), props.webhook().refillPeriodSeconds(),
                props.auth().capacity(), props.auth().refillPeriodSeconds());
    }

    /** Try to consume one token from the webhook bucket keyed by source IP. */
    public boolean tryConsumeWebhook(String sourceIp) {
        if (!props.enabled()) return true;
        return tryConsume(KEY_PREFIX_WEBHOOK + sourceIp, props.webhook());
    }

    /** Try to consume one token from the auth bucket keyed by source IP. */
    public boolean tryConsumeAuth(String sourceIp) {
        if (!props.enabled()) return true;
        return tryConsume(KEY_PREFIX_AUTH + sourceIp, props.auth());
    }

    /** Returns remaining tokens in the webhook bucket (for observability / tests). */
    public long remainingWebhook(String sourceIp) {
        return remaining(KEY_PREFIX_WEBHOOK + sourceIp, props.webhook());
    }

    /** Returns remaining tokens in the auth bucket (for observability / tests). */
    public long remainingAuth(String sourceIp) {
        return remaining(KEY_PREFIX_AUTH + sourceIp, props.auth());
    }

    private boolean tryConsume(String key, RateLimitProperties.Bucket cfg) {
        BucketProxy bucket = bucketFor(key, cfg);
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        return probe.isConsumed();
    }

    private long remaining(String key, RateLimitProperties.Bucket cfg) {
        return bucketFor(key, cfg).getAvailableTokens();
    }

    private BucketProxy bucketFor(String key, RateLimitProperties.Bucket cfg) {
        Bandwidth bandwidth = Bandwidth.builder()
                .capacity(cfg.capacity())
                .refillIntervally(cfg.capacity(), Duration.ofSeconds(cfg.refillPeriodSeconds()))
                .build();
        Supplier<BucketConfiguration> supplier = () -> BucketConfiguration.builder()
                .addLimit(bandwidth)
                .build();
        return proxyManager.builder()
                .build(key.getBytes(StandardCharsets.UTF_8), supplier);
    }

    @Override
    public void destroy() {
        try {
            redisClient.shutdown();
        } catch (Exception e) {
            log.warn("Lettuce client shutdown failed cleanly: {}", e.getMessage());
        }
    }
}
