package com.esusu.backend.webhook;

import static org.junit.jupiter.api.Assertions.*;

import com.esusu.backend.monnify.MonnifyEnvironment;
import com.esusu.backend.monnify.MonnifyProperties;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link WebhookSignatureVerifier} (Phase 12). No Spring
 * context — the verifier is a plain constructor + method.
 *
 * <p>Coverage focus:
 * <ul>
 *   <li>Valid HMAC-SHA512 signature computed by a parallel test-side
 *       implementation is accepted.</li>
 *   <li>Modified body (one flipped byte) fails.</li>
 *   <li>Wrong secret fails.</li>
 *   <li>Case-insensitive: uppercase hex signature still verifies.</li>
 *   <li>Null / blank inputs return false, do not throw.</li>
 * </ul>
 */
class WebhookSignatureVerifierTest {

    private static final String SECRET = "test-webhook-secret-do-not-use-in-live";

    private WebhookSignatureVerifier newVerifier(String secret) {
        MonnifyProperties props = new MonnifyProperties(
                "https://sandbox.monnify.com",
                "test-api-key",
                "test-secret-key",
                "TEST_CONTRACT_CODE",
                secret,
                MonnifyEnvironment.SANDBOX);
        return new WebhookSignatureVerifier(props);
    }

    /** Parallel HMAC-SHA512 implementation used only in this test. */
    private static String hmacSha512Hex(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            byte[] digest = mac.doFinal(body);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    @DisplayName("valid signature is accepted")
    void validSignature() {
        WebhookSignatureVerifier v = newVerifier(SECRET);
        byte[] body = "{\"eventType\":\"SUCCESSFUL_TRANSACTION\"}".getBytes(StandardCharsets.UTF_8);
        String sig = hmacSha512Hex(body, SECRET);
        assertTrue(v.verify(body, sig));
    }

    @Test
    @DisplayName("modified body fails signature check (one flipped byte)")
    void modifiedBodyFails() {
        WebhookSignatureVerifier v = newVerifier(SECRET);
        byte[] body = "{\"eventType\":\"SUCCESSFUL_TRANSACTION\"}".getBytes(StandardCharsets.UTF_8);
        String sig = hmacSha512Hex(body, SECRET);

        // Flip one byte. Even a single-bit change should catastrophically break HMAC.
        byte[] modified = body.clone();
        modified[5] = (byte) (modified[5] ^ 0x01);

        assertFalse(v.verify(modified, sig));
    }

    @Test
    @DisplayName("signature computed with a different secret fails")
    void wrongSecretFails() {
        WebhookSignatureVerifier v = newVerifier(SECRET);
        byte[] body = "hello".getBytes(StandardCharsets.UTF_8);
        String badSig = hmacSha512Hex(body, "different-secret");
        assertFalse(v.verify(body, badSig));
    }

    @Test
    @DisplayName("uppercase hex signature still verifies (case-insensitive)")
    void uppercaseHexVerifies() {
        WebhookSignatureVerifier v = newVerifier(SECRET);
        byte[] body = "hello".getBytes(StandardCharsets.UTF_8);
        String sig = hmacSha512Hex(body, SECRET).toUpperCase();
        assertTrue(v.verify(body, sig));
    }

    @Test
    @DisplayName("null / blank signature returns false, does not throw")
    void nullOrBlankSignatureReturnsFalse() {
        WebhookSignatureVerifier v = newVerifier(SECRET);
        byte[] body = "x".getBytes(StandardCharsets.UTF_8);
        assertFalse(v.verify(body, null));
        assertFalse(v.verify(body, ""));
        assertFalse(v.verify(body, "   "));
    }

    @Test
    @DisplayName("null body returns false, does not throw")
    void nullBodyReturnsFalse() {
        WebhookSignatureVerifier v = newVerifier(SECRET);
        assertFalse(v.verify(null, "any-signature-here"));
    }

    @Test
    @DisplayName("empty body verifies against the empty-body HMAC (not a bug)")
    void emptyBodyIsAValidBody() {
        // An empty POST body is a legitimate case — signature should still work.
        WebhookSignatureVerifier v = newVerifier(SECRET);
        byte[] empty = new byte[0];
        String sig = hmacSha512Hex(empty, SECRET);
        assertTrue(v.verify(empty, sig));
    }
}
