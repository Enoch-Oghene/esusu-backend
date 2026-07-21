package com.esusu.backend.user;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.common.crypto.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Registered user of the Esusu platform.
 *
 * <p>Table name is {@code users} (not {@code user}) because {@code user}
 * is a reserved keyword in Postgres.
 *
 * <p><b>Phase 11 changes:</b>
 * <ul>
 *   <li>{@link #bvn} / {@link #nin} — now encrypted at rest via
 *       {@link EncryptedStringConverter}. Column stays {@code TEXT}
 *       because the converter's envelope ({@code v1:<b64iv>:<b64ct>})
 *       is longer than raw plaintext. Pre-Phase-11 rows continue to
 *       read through unchanged (see the converter's Javadoc).</li>
 *   <li>{@link #role} — new platform-level role, gates admin endpoints
 *       (previously placeholder-gated to KYC_TIER_2 in Phase 10).</li>
 *   <li>{@link #transactionPinHash} — BCrypt hash of the transaction
 *       PIN, required for payout / loan actions via the
 *       {@code @RequiresTransactionPin} aspect.</li>
 *   <li>{@link #lastSeenIp} / {@link #lastSeenAt} — populated on every
 *       successful login for basic session-context audit.</li>
 * </ul>
 */
@Entity
@Table(name = "users")
public class User extends BaseEntity {

    @Column(name = "phone", nullable = false, length = 32)
    private String phone;

    @Column(name = "email", length = 255)
    private String email;

    /** BCrypt hash. Nullable during the OTP-verification window before password is set. */
    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "kyc_tier", nullable = false, length = 16)
    private KycTier kycTier = KycTier.TIER_0;

    /**
     * Bank Verification Number. Encrypted at rest via the converter
     * (Phase 11). Never log this value at any level — the Logback PII
     * redactor scrubs BVN-shaped 11-digit strings defensively, but
     * source-side vigilance is still the primary control.
     */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "bvn", columnDefinition = "text")
    private String bvn;

    /** National Identification Number. Same encryption + logging treatment as {@link #bvn}. */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "nin", columnDefinition = "text")
    private String nin;

    /** Behavioural score used by the loan eligibility engine (§9). Delta events in trust_score_events. */
    @Column(name = "trust_score", nullable = false)
    private int trustScore = 0;

    @Column(name = "is_verified", nullable = false)
    private boolean isVerified = false;

    /** Bound device fingerprint — new-device login triggers re-verification (Phase 11 device binding). */
    @Column(name = "device_id", length = 255)
    private String deviceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private UserStatus status = UserStatus.ACTIVE;

    /** Platform role — USER by default, ADMIN for platform operators. */
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    private Role role = Role.USER;

    /**
     * BCrypt hash of the transaction PIN. Nullable — set on first PIN
     * enrolment via {@code POST /api/v1/users/me/pin}. Actions gated by
     * {@code @RequiresTransactionPin} return 428 (Precondition Required)
     * if this is null when they run.
     */
    @Column(name = "transaction_pin_hash", length = 255)
    private String transactionPinHash;

    /** Source IP of the most recent successful login. */
    @Column(name = "last_seen_ip", length = 64)
    private String lastSeenIp;

    /** Timestamp of the most recent successful login. */
    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    // ------------------------------------------------------------------------
    // Getters / setters
    // ------------------------------------------------------------------------

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public KycTier getKycTier() { return kycTier; }
    public void setKycTier(KycTier kycTier) { this.kycTier = kycTier; }

    public String getBvn() { return bvn; }
    public void setBvn(String bvn) { this.bvn = bvn; }

    public String getNin() { return nin; }
    public void setNin(String nin) { this.nin = nin; }

    public int getTrustScore() { return trustScore; }
    public void setTrustScore(int trustScore) { this.trustScore = trustScore; }

    public boolean isVerified() { return isVerified; }
    public void setVerified(boolean verified) { isVerified = verified; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public UserStatus getStatus() { return status; }
    public void setStatus(UserStatus status) { this.status = status; }

    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }

    public String getTransactionPinHash() { return transactionPinHash; }
    public void setTransactionPinHash(String transactionPinHash) { this.transactionPinHash = transactionPinHash; }

    public String getLastSeenIp() { return lastSeenIp; }
    public void setLastSeenIp(String lastSeenIp) { this.lastSeenIp = lastSeenIp; }

    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }

    public long getVersion() { return version; }
}
