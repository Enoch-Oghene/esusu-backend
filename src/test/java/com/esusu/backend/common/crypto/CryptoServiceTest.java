package com.esusu.backend.common.crypto;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link CryptoService} (Phase 12). No Spring context —
 * the service takes a {@link CryptoProperties} directly and holds no
 * other dependencies.
 *
 * <p>Coverage focus:
 * <ul>
 *   <li>Round-trip — encrypt then decrypt returns the original.</li>
 *   <li>Envelope format — output starts with the {@code v1:} prefix.</li>
 *   <li>IV uniqueness — encrypting the same plaintext twice yields
 *       different ciphertexts (per-record IV, no nonce reuse).</li>
 *   <li>Backward-compat — decrypt on a plaintext-looking value (no
 *       {@code v1:} prefix) returns it unchanged. This is the migration
 *       hook that lets pre-Phase-11 rows keep working.</li>
 *   <li>Nulls — encrypt / decrypt handle null in/out for nullable
 *       columns (BVN, NIN).</li>
 *   <li>Tampering — a modified ciphertext fails to decrypt (GCM's
 *       authentication tag catches it).</li>
 *   <li>Short / bad key — constructor rejects it loudly rather than
 *       silently accepting a weak key.</li>
 * </ul>
 */
class CryptoServiceTest {

    private CryptoService crypto;
    private CryptoProperties props;

    @BeforeEach
    void setUp() {
        // 32-byte AES-256 key encoded base64.
        byte[] keyBytes = new byte[32];
        for (int i = 0; i < 32; i++) keyBytes[i] = (byte) i;
        props = new CryptoProperties(Base64.getEncoder().encodeToString(keyBytes));
        crypto = new CryptoService(props);
    }

    // ------------------------------------------------------------------
    // Round-trip
    // ------------------------------------------------------------------

    @Test
    @DisplayName("encrypt then decrypt returns the original")
    void roundTrip() {
        String plain = "22233344455";  // BVN-shaped
        String ct = crypto.encrypt(plain);
        assertNotNull(ct);
        assertNotEquals(plain, ct);
        assertEquals(plain, crypto.decrypt(ct));
    }

    @Test
    @DisplayName("encrypt-decrypt round trip preserves multi-byte UTF-8")
    void roundTripUtf8() {
        String plain = "some \u00e9\u00e8\u00ea unicode";
        assertEquals(plain, crypto.decrypt(crypto.encrypt(plain)));
    }

    // ------------------------------------------------------------------
    // Envelope format
    // ------------------------------------------------------------------

    @Test
    @DisplayName("encrypted output carries the v1: envelope prefix")
    void envelopePrefix() {
        String ct = crypto.encrypt("hello");
        assertTrue(ct.startsWith(CryptoService.VERSION_PREFIX),
                "expected v1: prefix, got " + ct);
        // Envelope shape: v1:<b64iv>:<b64ct>
        String[] parts = ct.substring(CryptoService.VERSION_PREFIX.length()).split(":");
        assertEquals(2, parts.length,
                "envelope must be v1:<iv>:<ct>, got " + ct);
    }

    @Test
    @DisplayName("same plaintext encrypts to different ciphertexts (per-record IV)")
    void ivUniquenessAcrossRuns() {
        String plain = "identical input";
        String ct1 = crypto.encrypt(plain);
        String ct2 = crypto.encrypt(plain);
        assertNotEquals(ct1, ct2,
                "two encryptions of the same plaintext MUST differ (per-record IV)");
        // But both must decrypt back to the same value.
        assertEquals(plain, crypto.decrypt(ct1));
        assertEquals(plain, crypto.decrypt(ct2));
    }

    // ------------------------------------------------------------------
    // Backward-compatibility with pre-Phase-11 plaintext values
    // ------------------------------------------------------------------

    @Test
    @DisplayName("decrypting a plaintext-looking value returns it unchanged")
    void backwardCompatPlaintextPassthrough() {
        // No v1: prefix means "assume pre-Phase-11 plaintext, pass through".
        // This is the migration hook.
        assertEquals("11122233344", crypto.decrypt("11122233344"));
        assertEquals("hello", crypto.decrypt("hello"));
    }

    // ------------------------------------------------------------------
    // Null handling
    // ------------------------------------------------------------------

    @Test
    @DisplayName("null in => null out (nullable columns)")
    void nullSafety() {
        assertNull(crypto.encrypt(null));
        assertNull(crypto.decrypt(null));
    }

    // ------------------------------------------------------------------
    // Tampering detection
    // ------------------------------------------------------------------

    @Test
    @DisplayName("tampered ciphertext fails to decrypt (GCM auth-tag catch)")
    void tamperedCiphertext() {
        String plain = "sensitive value";
        String ct = crypto.encrypt(plain);
        // Flip one character in the ciphertext-body part.
        String[] parts = ct.substring(CryptoService.VERSION_PREFIX.length()).split(":");
        String tamperedBody = parts[1].charAt(0) == 'A'
                ? "B" + parts[1].substring(1)
                : "A" + parts[1].substring(1);
        String tampered = CryptoService.VERSION_PREFIX + parts[0] + ":" + tamperedBody;
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(tampered));
    }

    @Test
    @DisplayName("malformed envelope (missing colon) is rejected loudly")
    void malformedEnvelope() {
        String bad = CryptoService.VERSION_PREFIX + "no_second_part";
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(bad));
    }

    // ------------------------------------------------------------------
    // Key validation at construction
    // ------------------------------------------------------------------

    @Test
    @DisplayName("short key is rejected at construction")
    void shortKeyRejected() {
        byte[] tooShort = new byte[16]; // AES-128 key, not the AES-256 we want
        CryptoProperties badProps = new CryptoProperties(
                Base64.getEncoder().encodeToString(tooShort));
        assertThrows(IllegalStateException.class, () -> new CryptoService(badProps));
    }

    @Test
    @DisplayName("different key cannot decrypt the other key's ciphertext")
    void keySeparation() {
        // Encrypt with the default test key.
        String ct = crypto.encrypt("secret");
        // Build a service with a different key.
        byte[] otherKeyBytes = new byte[32];
        for (int i = 0; i < 32; i++) otherKeyBytes[i] = (byte) (0xFF - i);
        CryptoProperties otherProps = new CryptoProperties(
                Base64.getEncoder().encodeToString(otherKeyBytes));
        CryptoService other = new CryptoService(otherProps);
        assertThrows(IllegalStateException.class, () -> other.decrypt(ct));
    }
}
