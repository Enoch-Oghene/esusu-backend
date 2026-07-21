package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyApiClient;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class LocalMonnifyApiClient extends MonnifyApiClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyApiClient.class);

    public LocalMonnifyApiClient() {
        super(null, null, null);
        log.info("[LocalMonnifyStub] api client active — direct calls to this bean will throw");
    }

    @Override
    public <T> T get(String uri, Class<T> responseType) {
        throw unsupported("GET " + uri);
    }

    @Override
    public <T> T get(String uri, ParameterizedTypeReference<T> responseType) {
        throw unsupported("GET " + uri);
    }

    @Override
    public <T> T post(String uri, Object requestBody, Class<T> responseType) {
        throw unsupported("POST " + uri);
    }

    @Override
    public Duration maxCallLatency() {
        return Duration.ZERO;
    }

    private static UnsupportedOperationException unsupported(String call) {
        return new UnsupportedOperationException(
                "LocalMonnifyApiClient reached for " + call + ". Under `local` every "
                        + "specialized client is stubbed; hitting the base client means "
                        + "a caller bypassed its stub. Fix the caller, don't relax the stub.");
    }
}
