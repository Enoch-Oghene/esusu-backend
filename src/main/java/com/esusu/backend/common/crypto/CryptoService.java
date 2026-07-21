package com.esusu.backend.common.crypto;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(CryptoProperties.class)
@Profile("!test")
public class CryptoService {

    /** Envelope prefix on written ciphertexts. Also used as a sentinel by callers reading back plaintext-looking values. */
    public static final String VERSION_PREFIX = "v1:";

    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_LEN = 12;

    private final SecretKeySpec keySpec;
    private final SecureRandom random = new SecureRandom();

    public CryptoService(CryptoProperties props) {
        byte[] keyBytes = Base64.getDecoder().decode(props.key().trim());
        if (keyBytes.length != 32) {
            throw new IllegalStateException(
                    "esusu.crypto.key must decode to 32 bytes (AES-256). Got " + keyBytes.length
                    + " bytes. Generate with: openssl rand -base64 32");
        }
        this.keySpec = new SecretKeySpec(keyBytes, "AES");
    }

    /** Returns null for null input (nullable BVN/NIN columns). */
    public String encrypt(String plaintext) {
        if (plaintext == null) return null;
        try {
            byte[] iv = new byte[IV_LEN];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance(TRANSFORM);
            c.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return VERSION_PREFIX
                    + Base64.getEncoder().encodeToString(iv) + ":"
                    + Base64.getEncoder().encodeToString(ct);
        } catch (Exception e) {
            throw new IllegalStateException("PII encryption failed", e);
        }
    }

    /**
     * Returns null for null input. If the stored value doesn't carry the
     * {@link #VERSION_PREFIX} envelope it's assumed to be pre-Phase-11
     * plaintext and returned as-is — see the class Javadoc for the
     * backward-compat rationale.
     */
    public String decrypt(String stored) {
        if (stored == null) return null;
        if (!stored.startsWith(VERSION_PREFIX)) {
            // Backward-compat: value pre-dates Phase 11. Not an error.
            return stored;
        }
        String[] parts = stored.substring(VERSION_PREFIX.length()).split(":");
        if (parts.length != 2) {
            throw new IllegalStateException("Malformed encrypted envelope");
        }
        try {
            byte[] iv = Base64.getDecoder().decode(parts[0]);
            byte[] ct = Base64.getDecoder().decode(parts[1]);
            Cipher c = Cipher.getInstance(TRANSFORM);
            c.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("PII decryption failed", e);
        }
    }
}
