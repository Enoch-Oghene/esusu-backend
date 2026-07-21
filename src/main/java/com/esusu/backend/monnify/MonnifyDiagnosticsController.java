package com.esusu.backend.monnify;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Phase 2 smoke-test surface (spec §2 phase breakdown).
 *
 * <p>{@code GET /api/v1/diagnostics/monnify-auth} triggers a real
 * authentication call against Monnify — cached or fresh — and returns
 * {@code {"authenticated": true}} on success. Failure surfaces as HTTP
 * 500 with a specific {@link MonnifyAuthException} message so the
 * smoke test / operator sees exactly what went wrong (bad key, sandbox
 * unreachable, invalid response) without needing to grep server logs.
 *
 * <p>Profile-scoped to {@code sandbox} and {@code live} to match the
 * {@link MonnifyConfig} beans it depends on. Do NOT relax this — an
 * open diagnostics endpoint in production would leak partner state
 * without any auth checks (auth wiring lands in Phase 3).
 */
@RestController
@RequestMapping("/api/v1/diagnostics")
@Profile({"sandbox", "live"})
public class MonnifyDiagnosticsController {

    private static final Logger log = LoggerFactory.getLogger(MonnifyDiagnosticsController.class);

    private final MonnifyAuthService auth;
    private final MonnifyProperties props;

    public MonnifyDiagnosticsController(MonnifyAuthService auth, MonnifyProperties props) {
        this.auth = auth;
        this.props = props;
    }

    @GetMapping("/monnify-auth")
    public ResponseEntity<Map<String, Object>> monnifyAuth() {
        try {
            String token = auth.getBearerToken();

            // Log only the token length + prefix, never the value.
            log.info("Monnify auth diagnostic succeeded (environment={}, tokenLen={}, tokenPrefix={}…)",
                    props.environment(),
                    token.length(),
                    token.length() > 4 ? token.substring(0, 4) : "");

            return ResponseEntity.ok(Map.of(
                    "authenticated", true,
                    "environment", props.environment().name()
            ));

        } catch (MonnifyAuthException e) {
            log.warn("Monnify auth diagnostic failed: {}", e.getMessage());
            return ResponseEntity.status(500).body(Map.of(
                    "authenticated", false,
                    "environment", props.environment().name(),
                    "error", e.getMessage()
            ));
        }
    }
}
