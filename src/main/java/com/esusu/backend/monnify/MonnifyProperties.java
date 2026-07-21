package com.esusu.backend.monnify;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Typed binding of the {@code monnify.*} configuration block. Every value
 * is injected via env var (via the {@code ${VAR}} placeholders in the
 * profile YAML) and NEVER hardcoded — this is what makes the sandbox → live
 * cutover a config change instead of a code change (spec §2).
 *
 * <p>Registered by {@link MonnifyConfig}, which is profile-scoped to
 * {@code sandbox} / {@code live}. The {@code local} profile does not
 * activate this class, so developers can run the app locally without any
 * Monnify keys. In {@code sandbox} / {@code live}, {@link Validated} + the
 * {@code @NotBlank} constraints below turn a missing key into a
 * fail-fast boot error with a specific message — much better than
 * failing on the first outbound API call.
 *
 * <p>{@code webhookSecret} is required at bind time even though it's not
 * consumed until Phase 9's webhook handler — cheaper to fail here than to
 * discover it missing on the first inbound webhook in production.
 */
@ConfigurationProperties(prefix = "monnify")
@Validated
public record MonnifyProperties(

        /** Sandbox: https://sandbox.monnify.com. Live: https://api.monnify.com. */
        @NotBlank String baseUrl,

        /** Public API key from the Monnify dashboard (Developers > API Keys & Contracts). */
        @NotBlank String apiKey,

        /** Secret key, paired with apiKey via Basic auth to obtain a Bearer token. */
        @NotBlank String secretKey,

        /** Merchant contract code, required on most collection/disbursement endpoints. */
        @NotBlank String contractCode,

        /** Shared secret used to validate inbound webhook signatures (§10). */
        @NotBlank String webhookSecret,

        /** Which Monnify environment this profile targets. */
        @NotNull MonnifyEnvironment environment
) {
}
