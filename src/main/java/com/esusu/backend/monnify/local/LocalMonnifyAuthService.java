package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyAuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("local")
public class LocalMonnifyAuthService extends MonnifyAuthService {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyAuthService.class);

    /** Obvious fake so anything that leaks this into a header is easy to spot. */
    static final String LOCAL_STUB_TOKEN = "LOCAL_STUB_TOKEN_DO_NOT_USE_IN_LIVE";

    public LocalMonnifyAuthService() {
        // Parent's ctor: (RestClient, StringRedisTemplate, MonnifyProperties)
        // — all three would be MonnifyConfig beans that don't exist under
        // `local`. Nulls are safe because every override below bypasses the
        // parent field access entirely.
        super(null, null, null);
        log.info("[LocalMonnifyStub] auth service active — no real Monnify calls will be made");
    }

    @Override
    public String getBearerToken() {
        return LOCAL_STUB_TOKEN;
    }

    @Override
    public void invalidateCachedToken() {
        // no-op — nothing was cached
    }

    // Note: parent's refreshToken() is package-private and can't be overridden
    // from this sub-package. It's fine — nothing under `local` reaches
    // that entry point; getBearerToken() short-circuits before it would.
}
