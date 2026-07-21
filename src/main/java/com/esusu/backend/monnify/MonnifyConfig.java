package com.esusu.backend.monnify;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Wires the Monnify integration core (spec §2).
 *
 * <p>Profile-scoped to {@code sandbox} and {@code live} deliberately —
 * the {@code local} profile does not load Monnify beans, so developers
 * running against docker-compose alone don't need Monnify credentials.
 * When active, {@link MonnifyProperties} is validated at boot; a missing
 * {@code MONNIFY_API_KEY} etc. fails the whole app rather than silently
 * disabling integration.
 *
 * <p>Everything Monnify-facing goes through the {@code monnifyRestClient}
 * bean defined here — its {@link BufferingClientHttpRequestFactory}
 * lets the {@link MonnifyLoggingInterceptor} read the response body
 * without consuming it for the actual deserialization step.
 */
@Configuration
@Profile({"sandbox", "live"})
@EnableConfigurationProperties(MonnifyProperties.class)
public class MonnifyConfig {

    /** Default connection and read timeouts for outbound Monnify calls. */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT    = Duration.ofSeconds(15);

    /**
     * Shared {@link RestClient} used by both {@link MonnifyAuthService}
     * (for login) and {@link MonnifyApiClient} (for every other call).
     * Callers set their own {@code Authorization} header per-call since
     * auth-endpoint uses Basic while API endpoints use Bearer.
     */
    @Bean
    public RestClient monnifyRestClient(MonnifyProperties props,
                                        MonnifyLoggingInterceptor loggingInterceptor) {
        SimpleClientHttpRequestFactory raw = new SimpleClientHttpRequestFactory();
        raw.setConnectTimeout((int) CONNECT_TIMEOUT.toMillis());
        raw.setReadTimeout((int) READ_TIMEOUT.toMillis());

        // Buffering the response body means the logging interceptor can
        // read it without exhausting the stream for the deserializer.
        ClientHttpRequestFactory buffered = new BufferingClientHttpRequestFactory(raw);

        return RestClient.builder()
                .baseUrl(props.baseUrl())
                .requestFactory(buffered)
                .requestInterceptor(loggingInterceptor)
                .build();
    }

    @Bean
    public MonnifyLoggingInterceptor monnifyLoggingInterceptor() {
        return new MonnifyLoggingInterceptor();
    }

    /**
     * Retry policy for idempotent Monnify GETs only (spec §2).
     *
     * <ul>
     *   <li>3 attempts total.</li>
     *   <li>Exponential backoff, capped at 4s so an operator waiting on a
     *       call doesn't sit through minute-long compound delays.</li>
     *   <li>Retries {@link HttpServerErrorException} (5xx) and
     *       {@link ResourceAccessException} (connection / read timeouts).</li>
     *   <li>Does NOT retry {@link org.springframework.web.client.HttpClientErrorException}
     *       (4xx) — retrying a client error changes nothing and can burn
     *       Monnify's rate limits.</li>
     * </ul>
     *
     * <p>Callers control whether to invoke this template — POSTs don't
     * use it at all (see {@link MonnifyApiClient#post}).
     */
    @Bean
    public RetryTemplate monnifyRetryTemplate() {
        Map<Class<? extends Throwable>, Boolean> retryable = new HashMap<>();
        retryable.put(HttpServerErrorException.class, true);
        retryable.put(ResourceAccessException.class, true);
        retryable.put(IOException.class, true);

        SimpleRetryPolicy retryPolicy = new SimpleRetryPolicy(3, retryable);

        ExponentialBackOffPolicy backoff = new ExponentialBackOffPolicy();
        backoff.setInitialInterval(500);   // 0.5s
        backoff.setMultiplier(2.0);         // doubles each retry
        backoff.setMaxInterval(4_000);      // cap at 4s

        RetryTemplate template = new RetryTemplate();
        template.setRetryPolicy(retryPolicy);
        template.setBackOffPolicy(backoff);
        return template;
    }
}
