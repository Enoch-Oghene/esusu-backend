package com.esusu.backend.webhook;

import com.esusu.backend.monnify.MonnifyProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * HMAC-SHA512 signature verification for inbound Monnify webhooks (spec §10).
 *
 * <p>Monnify signs the raw request body with the shared
 * {@code MONNIFY_WEBHOOK_SECRET} using HMAC-SHA512 and sends the
 * lowercase hex digest in the {@code monnify-signature} header. Any
 * transformation of the body (whitespace normalisation, key reordering,
 * charset conversion) breaks the signature, so verification MUST be
 * performed over the raw bytes captured by the controller BEFORE Jackson
 * deserializes them.
 *
 * <p>Comparison uses {@link MessageDigest#isEqual} which is
 * constant-time, defeating timing attacks that would otherwise let an
 * attacker probe the secret one byte at a time.
 *
 * <p>Profile-scoped to {@code sandbox / live} — the {@code local} profile
 * doesn't bind {@link MonnifyProperties}, so this bean isn't wanted there
 * (and the {@code /api/v1/webhooks/**} URL doesn't fire in local anyway).
 */
@Component
@Profile({"sandbox", "live"})
public class WebhookSignatureVerifier {

    private static final Logger log = LoggerFactory.getLogger(WebhookSignatureVerifier.class);

    private static final String HMAC_ALGO = "HmacSHA512";

    private final MonnifyProperties props;

    public WebhookSignatureVerifier(MonnifyProperties props) {
        this.props = props;
    }

    /**
     * @param rawBody the raw request body bytes as received (before Jackson deserialization)
     * @param providedSignature the value of the {@code monnify-signature} header;
     *                          may be {@code null} if absent
     * @return true iff the computed HMAC-SHA512 of {@code rawBody} matches
     *         {@code providedSignature} (case-insensitive hex compare)
     */
    public boolean verify(byte[] rawBody, String providedSignature) {
        if (rawBody == null || providedSignature == null || providedSignature.isBlank()) {
            log.warn("Webhook signature check failed: missing body ({}) or signature ({})",
                    rawBody == null ? "null" : rawBody.length + " bytes",
                    providedSignature == null ? "null" : "blank");
            return false;
        }

        String computed = computeHexHmac(rawBody, props.webhookSecret());

        // Constant-time compare on the lowercased bytes. Monnify sends
        // lowercase hex; be lenient about case so a client that upper-cased
        // it (curl idiom, etc.) still passes.
        byte[] computedBytes = computed.getBytes(StandardCharsets.US_ASCII);
        byte[] providedBytes = providedSignature.toLowerCase().getBytes(StandardCharsets.US_ASCII);
        boolean match = MessageDigest.isEqual(computedBytes, providedBytes);
        if (!match) {
            // NEVER log the computed HMAC or the secret. Length is fine as a
            // debug hint (a 128-char hex string is a well-formed SHA-512
            // digest; anything else is likely garbled at the client end).
            log.warn("Webhook signature mismatch: provided len={}, expected len=128",
                    providedSignature.length());
        }
        return match;
    }

    /**
     * Package-private for the smoke-test admin path only. Never expose
     * via HTTP: computing an HMAC over caller-supplied bytes is a signing
     * oracle and defeats the whole point.
     */
    static String computeHexHmac(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGO);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGO));
            byte[] digest = mac.doFinal(body);
            return toHexLower(digest);
        } catch (java.security.GeneralSecurityException e) {
            // HMAC-SHA512 is guaranteed to be present in every JVM — reaching
            // this branch means something has gone very wrong at the crypto
            // provider level. Bubble up as an unchecked so the request 500s
            // rather than silently accepting the webhook.
            throw new IllegalStateException("HMAC-SHA512 unavailable in this JVM", e);
        }
    }

    private static String toHexLower(byte[] bytes) {
        // Faster and dependency-free than Formatter / HexFormat (Java 17+
        // has HexFormat but this is small enough to inline). Lowercase to
        // match Monnify's on-the-wire format.
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(out);
    }

    private static final char[] HEX = "0123456789abcdef".toCharArray();
}
