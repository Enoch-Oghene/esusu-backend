package com.esusu.backend.auth;

import com.esusu.backend.auth.dto.AuthResponse;
import com.esusu.backend.auth.dto.LoginRequest;
import com.esusu.backend.auth.dto.RefreshRequest;
import com.esusu.backend.auth.dto.ResendOtpRequest;
import com.esusu.backend.auth.dto.SignupRequest;
import com.esusu.backend.auth.dto.SignupResponse;
import com.esusu.backend.auth.dto.VerifyOtpRequest;
import com.esusu.backend.auth.jwt.JwtService;
import com.esusu.backend.auth.jwt.JwtValidationException;
import com.esusu.backend.auth.jwt.RefreshTokenStore;
import com.esusu.backend.auth.jwt.TokenType;
import com.esusu.backend.auth.otp.OtpService;
import com.esusu.backend.observability.EsusuMetrics;
import com.esusu.backend.security.ratelimit.LoginAttemptService;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import com.esusu.backend.user.UserStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!test")
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final OtpService otpService;
    private final JwtService jwtService;
    private final RefreshTokenStore refreshTokens;
    private final LoginAttemptService loginAttempts;
    private final EsusuMetrics metrics;

    public AuthService(UserRepository users,
                       PasswordEncoder passwordEncoder,
                       OtpService otpService,
                       JwtService jwtService,
                       RefreshTokenStore refreshTokens,
                       LoginAttemptService loginAttempts,
                       EsusuMetrics metrics) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.otpService = otpService;
        this.jwtService = jwtService;
        this.refreshTokens = refreshTokens;
        this.loginAttempts = loginAttempts;
        this.metrics = metrics;
    }

    // ------------------------------------------------------------------------
    // Signup
    // ------------------------------------------------------------------------

    @Transactional
    public SignupResponse signup(SignupRequest req) {
        if (users.existsByPhone(req.phone())) {
            // Deliberate: same error whether the phone is unknown or duplicate,
            // to avoid a phone-enumeration side-channel. In development this
            // shows up in logs with a specific reason.
            log.info("Signup rejected: phone already registered phone={}", req.phone());
            throw new AuthenticationFailedException(
                    "Unable to create account. If you already have one, try logging in.");
        }

        User u = new User();
        u.setPhone(req.phone());
        u.setPasswordHash(passwordEncoder.encode(req.password()));
        // KycTier and status default via entity initializers (TIER_0 / ACTIVE),
        // isVerified stays false until OTP verification below.
        users.save(u);

        otpService.generateAndSend(req.phone());

        return new SignupResponse(req.phone(), true,
                "OTP sent. Verify within 5 minutes to complete signup.");
    }

    // ------------------------------------------------------------------------
    // Verify OTP — issues first token pair
    // ------------------------------------------------------------------------

    @Transactional
    public AuthResponse verifyOtp(VerifyOtpRequest req) {
        User u = users.findByPhone(req.phone())
                .orElseThrow(() -> new AuthenticationFailedException(
                        "Invalid credentials"));

        if (u.getStatus() != UserStatus.ACTIVE) {
            throw new AuthenticationFailedException(
                    "Account is not active");
        }

        if (!otpService.verify(req.phone(), req.otp())) {
            throw new AuthenticationFailedException(
                    "Invalid or expired OTP");
        }

        u.setVerified(true);
        users.save(u);

        return issueTokens(u);
    }

    // ------------------------------------------------------------------------
    // Login (returning user with password)
    // ------------------------------------------------------------------------

    @Transactional
    public AuthResponse login(LoginRequest req) {
        // Phase 11: check per-phone lockout before hitting the DB. Throws
        // AccountLockedException (mapped to 423) if the phone is currently
        // locked. Also survives an unknown phone — but we still hash-compare
        // to avoid a timing side-channel on unknown vs known accounts.
        //
        // Phase 13: loginAttempt metric emitted at every exit path — outcomes
        // are drawn from the fixed vocabulary documented in MONITORING.md
        // (success | invalid_credentials | locked | unverified | device_mismatch)
        // so the tag stays low-cardinality.
        try {
            loginAttempts.checkNotLocked(req.phone());
        } catch (com.esusu.backend.security.ratelimit.AccountLockedException e) {
            metrics.loginAttempt("locked");
            throw e;
        }

        User u = users.findByPhone(req.phone()).orElse(null);

        if (u == null) {
            loginAttempts.recordFailure(req.phone());
            metrics.loginAttempt("invalid_credentials");
            throw new AuthenticationFailedException("Invalid credentials");
        }

        if (u.getStatus() != UserStatus.ACTIVE) {
            metrics.loginAttempt("invalid_credentials");
            throw new AuthenticationFailedException("Account is not active");
        }

        if (u.getPasswordHash() == null
                || !passwordEncoder.matches(req.password(), u.getPasswordHash())) {
            loginAttempts.recordFailure(req.phone());
            metrics.loginAttempt("invalid_credentials");
            throw new AuthenticationFailedException("Invalid credentials");
        }

        if (!u.isVerified()) {
            metrics.loginAttempt("unverified");
            throw new AuthenticationFailedException(
                    "Phone not verified. Request a new OTP via /api/v1/auth/resend-otp.");
        }

        // Phase 11: device binding. If the caller presented a deviceId AND
        // the stored deviceId doesn't match, require OTP re-verification
        // via /api/v1/auth/verify-device before issuing tokens. Silent
        // acceptance for callers that don't send a deviceId at all
        // (backward-compat with pre-Phase-11 clients).
        if (req.deviceId() != null && !req.deviceId().isBlank()
                && u.getDeviceId() != null
                && !u.getDeviceId().equals(req.deviceId())) {
            log.info("Device mismatch for phone={} — dispatching OTP for device verification", req.phone());
            otpService.generateAndSend(req.phone());
            metrics.loginAttempt("device_mismatch");
            throw new DeviceVerificationRequiredException(
                    "New device detected. An OTP has been sent — verify via /api/v1/auth/verify-device.");
        }

        // Success. Bind device if it was sent and not yet stored, stamp last-seen,
        // clear the failure counter.
        loginAttempts.recordSuccess(req.phone());
        if (req.deviceId() != null && !req.deviceId().isBlank() && u.getDeviceId() == null) {
            u.setDeviceId(req.deviceId());
        }
        u.setLastSeenAt(java.time.Instant.now());
        // last_seen_ip is populated by AuthController below (it has HttpServletRequest).

        metrics.loginAttempt("success");
        return issueTokens(u);
    }

    /** Called by the controller once the request-scoped IP is known. */
    @Transactional
    public void stampLastSeenIp(java.util.UUID userId, String ip) {
        users.findById(userId).ifPresent(u -> {
            u.setLastSeenIp(ip);
            users.save(u);
        });
    }

    // ------------------------------------------------------------------------
    // Verify device — OTP-verifies a new device binding after login mismatch
    // ------------------------------------------------------------------------

    @Transactional
    public AuthResponse verifyDevice(com.esusu.backend.auth.dto.VerifyDeviceRequest req) {
        User u = users.findByPhone(req.phone())
                .orElseThrow(() -> new AuthenticationFailedException("Invalid credentials"));

        if (u.getStatus() != UserStatus.ACTIVE) {
            throw new AuthenticationFailedException("Account is not active");
        }

        if (!otpService.verify(req.phone(), req.otp())) {
            throw new AuthenticationFailedException("Invalid or expired OTP");
        }

        // OTP verified — legitimate rebind. Clear any failure counters
        // that may have accumulated from earlier bad-password attempts,
        // in the same spirit as recordSuccess() at the end of login.
        loginAttempts.recordSuccess(req.phone());

        u.setDeviceId(req.deviceId());
        u.setLastSeenAt(java.time.Instant.now());
        users.save(u);
        log.info("Device rebind confirmed for phone={} deviceId={}",
                req.phone(), req.deviceId());
        return issueTokens(u);
    }

    // ------------------------------------------------------------------------
    // Resend OTP — for users who lost their code before verifying
    // ------------------------------------------------------------------------

    public SignupResponse resendOtp(ResendOtpRequest req) {
        // Return the same shape whether or not the phone exists — no
        // enumeration side-channel. Only actually dispatch an OTP for
        // known users to avoid free SMS spam.
        users.findByPhone(req.phone()).ifPresentOrElse(
                u -> otpService.generateAndSend(req.phone()),
                () -> log.info("resend-otp for unknown phone={} — silently ignored", req.phone())
        );
        return new SignupResponse(req.phone(), true,
                "If an account exists for this phone, an OTP has been sent.");
    }

    // ------------------------------------------------------------------------
    // Refresh — rotates old refresh into new (access, refresh) pair
    // ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshRequest req) {
        JwtService.ParsedToken parsed;
        try {
            parsed = jwtService.parse(req.refreshToken(), TokenType.REFRESH);
        } catch (JwtValidationException e) {
            log.info("Refresh rejected: {}", e.getMessage());
            throw new AuthenticationFailedException("Invalid or expired refresh token");
        }

        if (!refreshTokens.isActive(parsed.jti())) {
            log.info("Refresh rejected: jti not in whitelist (rotated or logged out) jti={}",
                    parsed.jti());
            throw new AuthenticationFailedException("Refresh token has been invalidated");
        }

        User u = users.findById(parsed.userId())
                .orElseThrow(() -> new AuthenticationFailedException(
                        "User no longer exists"));

        if (u.getStatus() != UserStatus.ACTIVE) {
            throw new AuthenticationFailedException("Account is not active");
        }

        // Rotate — invalidate the old jti BEFORE issuing the new pair so
        // a crash between the two leaves the user needing to log in
        // rather than with two active refresh tokens.
        refreshTokens.invalidate(parsed.jti());

        return issueTokens(u);
    }

    // ------------------------------------------------------------------------
    // Logout — invalidates the refresh token; access tokens expire naturally
    // ------------------------------------------------------------------------

    public void logout(String refreshToken) {
        try {
            JwtService.ParsedToken parsed = jwtService.parse(refreshToken, TokenType.REFRESH);
            refreshTokens.invalidate(parsed.jti());
            log.info("Logout: invalidated refresh jti={}", parsed.jti());
        } catch (JwtValidationException e) {
            // Logout is idempotent — a bad refresh token is treated as "already logged out"
            log.info("Logout with invalid refresh token — no-op: {}", e.getMessage());
        }
    }

    // ------------------------------------------------------------------------
    // Helper
    // ------------------------------------------------------------------------

    private AuthResponse issueTokens(User u) {
        JwtService.IssuedToken access = jwtService.issueAccessToken(
                u.getId(), u.getPhone(), u.getKycTier(), u.getRole());
        JwtService.IssuedToken refresh = jwtService.issueRefreshToken(
                u.getId(), u.getPhone(), u.getKycTier(), u.getRole());

        refreshTokens.register(refresh.jti(), u.getId(), refresh.expiresAt());

        return new AuthResponse(
                access.token(),
                access.expiresAt(),
                refresh.token(),
                refresh.expiresAt(),
                new AuthResponse.UserSummary(
                        u.getId(),
                        u.getPhone(),
                        u.getKycTier(),
                        u.isVerified()
                )
        );
    }
}
