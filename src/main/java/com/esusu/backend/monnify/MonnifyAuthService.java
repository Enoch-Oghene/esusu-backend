package com.esusu.backend.monnify;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;


@Service
@Profile({"sandbox", "live"})
public class MonnifyAuthService {

    private static final Logger log = LoggerFactory.getLogger(MonnifyAuthService.class);

    /** Redis key under which the current Bearer token is cached. Global (per-app), not per-user. */
    public static final String TOKEN_CACHE_KEY = "monnify:auth:token";

    /** How many seconds before Monnify's stated expiry we consider the token expired. */
    private static final long TTL_BUFFER_SECONDS = 300;  // 5 minutes

    /** Floor for the cache TTL — even if Monnify returns something wild, we cache for at least this long. */
    private static final long MIN_TTL_SECONDS = 60;

    private final RestClient monnifyRestClient;
    private final StringRedisTemplate redis;
    private final MonnifyProperties props;

    public MonnifyAuthService(RestClient monnifyRestClient,
                              StringRedisTemplate redis,
                              MonnifyProperties props) {
        this.monnifyRestClient = monnifyRestClient;
        this.redis = redis;
        this.props = props;
    }

    /**
     * Returns a Bearer token ready to be dropped into an
     * {@code Authorization} header. Prefers the cached value; falls back
     * to a fresh login on cache miss.
     */
    public String getBearerToken() {
        String cached = redis.opsForValue().get(TOKEN_CACHE_KEY);
        if (cached != null && !cached.isBlank()) {
            return cached;
        }
        return refreshToken();
    }

    /**
     * Removes the cached token. Called by {@link MonnifyApiClient} on
     * receiving a downstream 401 (token was revoked or expired earlier
     * than we thought), so the next {@link #getBearerToken()} call forces
     * a re-login.
     */
    public void invalidateCachedToken() {
        boolean existed = Boolean.TRUE.equals(redis.delete(TOKEN_CACHE_KEY));
        if (existed) {
            log.info("Invalidated cached Monnify token");
        }
    }

    /**
     * Forces a fresh login against Monnify regardless of cache state.
     * Package-private for testing; production callers should use
     * {@link #getBearerToken()} to preserve caching.
     */
    String refreshToken() {
        String basicAuth = Base64.getEncoder().encodeToString(
                (props.apiKey() + ":" + props.secretKey()).getBytes(StandardCharsets.UTF_8));

        LoginResponse response;
        try {
            response = monnifyRestClient.post()
                    .uri("/api/v1/auth/login")
                    .header(HttpHeaders.AUTHORIZATION, "Basic " + basicAuth)
                    .contentType(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(LoginResponse.class);
        } catch (HttpClientErrorException e) {
            // 4xx — usually bad credentials. Never retry; surface a specific
            // error so ops rotates the key rather than seeing a generic 500.
            throw new MonnifyAuthException(
                    "Monnify auth rejected credentials (HTTP " + e.getStatusCode().value()
                            + ", environment=" + props.environment() + "). "
                            + "Verify MONNIFY_API_KEY / MONNIFY_SECRET_KEY match the dashboard.",
                    e);
        } catch (HttpServerErrorException e) {
            throw new MonnifyAuthException(
                    "Monnify auth failed with HTTP " + e.getStatusCode().value()
                            + " — Monnify itself appears to be having trouble.",
                    e);
        } catch (ResourceAccessException e) {
            throw new MonnifyAuthException(
                    "Cannot reach Monnify at " + props.baseUrl() + ": " + e.getMessage(),
                    e);
        }

        if (response == null || !response.requestSuccessful() || response.responseBody() == null) {
            throw new MonnifyAuthException(
                    "Monnify auth returned a non-success envelope: "
                            + (response == null ? "<null>" : response.responseMessage()));
        }

        String token = response.responseBody().accessToken();
        if (token == null || token.isBlank()) {
            throw new MonnifyAuthException("Monnify auth returned an empty access token");
        }

        long expiresIn = response.responseBody().expiresIn();
        long ttlSeconds = Math.max(MIN_TTL_SECONDS, expiresIn - TTL_BUFFER_SECONDS);

        redis.opsForValue().set(TOKEN_CACHE_KEY, token, Duration.ofSeconds(ttlSeconds));

        log.info("Obtained fresh Monnify token (environment={}, expiresIn={}s, cachedFor={}s)",
                props.environment(), expiresIn, ttlSeconds);

        return token;
    }
}
