package com.esusu.backend.monnify;

import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@Component
@Profile({"sandbox", "live"})
public class MonnifyApiClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyApiClient.class);

    private final RestClient monnifyRestClient;
    private final MonnifyAuthService auth;
    private final RetryTemplate retryTemplate;

    public MonnifyApiClient(RestClient monnifyRestClient,
                            MonnifyAuthService auth,
                            RetryTemplate monnifyRetryTemplate) {
        this.monnifyRestClient = monnifyRestClient;
        this.auth = auth;
        this.retryTemplate = monnifyRetryTemplate;
    }

    /**
     * Retryable GET. Only 5xx and network errors are retried; 4xx bubbles
     * up immediately since retrying a client error changes nothing.
     */
    public <T> T get(String uri, Class<T> responseType) {
        return retryTemplate.execute(ctx -> executeWithAuthRetry(
                () -> monnifyRestClient.get()
                        .uri(uri)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.getBearerToken())
                        .accept(MediaType.APPLICATION_JSON)
                        .retrieve()
                        .body(responseType),
                "GET", uri));
    }

    /**
     * Retryable GET returning a parameterized type (e.g. {@code List<Bank>}).
     */
    public <T> T get(String uri, ParameterizedTypeReference<T> responseType) {
        return retryTemplate.execute(ctx -> executeWithAuthRetry(
                () -> monnifyRestClient.get()
                        .uri(uri)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.getBearerToken())
                        .accept(MediaType.APPLICATION_JSON)
                        .retrieve()
                        .body(responseType),
                "GET", uri));
    }

    /**
     * Non-retrying POST. Callers are responsible for idempotency (spec §5) —
     * pass a stable reference on the request body so a repeated call from
     * the client side is safe.
     */
    public <T> T post(String uri, Object requestBody, Class<T> responseType) {
        return executeWithAuthRetry(
                () -> monnifyRestClient.post()
                        .uri(uri)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.getBearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .body(requestBody)
                        .retrieve()
                        .body(responseType),
                "POST", uri);
    }

    /**
     * Runs the call, and if the response is 401, invalidates the cached
     * token and retries once. Any other error propagates as
     * {@link MonnifyApiException}.
     */
    private <T> T executeWithAuthRetry(Supplier<T> call, String method, String uri) {
        try {
            return call.get();
        } catch (HttpClientErrorException.Unauthorized e) {
            log.info("Monnify returned 401 on {} {}; refreshing token and retrying once", method, uri);
            auth.invalidateCachedToken();
            try {
                return call.get();
            } catch (HttpClientErrorException.Unauthorized retryE) {
                throw new MonnifyApiException(
                        "Monnify rejected the refreshed token — credentials may have been rotated.",
                        retryE.getStatusCode().value(),
                        retryE.getResponseBodyAsString(),
                        retryE);
            } catch (HttpClientErrorException | HttpServerErrorException retryE) {
                throw new MonnifyApiException(
                        "Monnify " + method + " " + uri + " failed after token refresh",
                        retryE.getStatusCode().value(),
                        retryE.getResponseBodyAsString(),
                        retryE);
            }
        } catch (HttpClientErrorException e) {
            // Non-401 client errors — bubble up with the response body intact.
            throw new MonnifyApiException(
                    "Monnify " + method + " " + uri + " returned HTTP " + e.getStatusCode().value(),
                    e.getStatusCode().value(),
                    e.getResponseBodyAsString(),
                    e);
        } catch (HttpServerErrorException e) {
            // Rethrow so the RetryTemplate (for GETs) sees it and can retry.
            throw e;
        } catch (ResourceAccessException e) {
            // Network / socket — also retried for GETs by the RetryTemplate.
            throw e;
        }
    }

    /**
     * How long the outermost retry loop might occupy a thread in the
     * worst case, if all backoffs fire. Exposed for admin diagnostics —
     * callers can log or expose this so an operator knows the ceiling.
     */
    public Duration maxCallLatency() {
        // Best-effort estimate matching MonnifyConfig's retry policy:
        // 3 attempts × (initial 500ms + max backoff 4s) ≈ 5s upper bound.
        return Duration.ofSeconds(5);
    }
}
