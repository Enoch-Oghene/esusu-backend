package com.esusu.backend.auth;

import com.esusu.backend.auth.dto.AuthResponse;
import com.esusu.backend.auth.dto.LoginRequest;
import com.esusu.backend.auth.dto.RefreshRequest;
import com.esusu.backend.auth.dto.ResendOtpRequest;
import com.esusu.backend.auth.dto.SignupRequest;
import com.esusu.backend.auth.dto.SignupResponse;
import com.esusu.backend.auth.dto.VerifyDeviceRequest;
import com.esusu.backend.auth.dto.VerifyOtpRequest;
import com.esusu.backend.security.ratelimit.AccountLockedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/v1/auth")
@Profile("!test")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/signup")
    public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(auth.signup(req));
    }

    @PostMapping("/verify-otp")
    public AuthResponse verifyOtp(@Valid @RequestBody VerifyOtpRequest req,
                                  HttpServletRequest servletReq) {
        AuthResponse resp = auth.verifyOtp(req);
        auth.stampLastSeenIp(resp.user().id(), clientIp(servletReq));
        return resp;
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req,
                              HttpServletRequest servletReq) {
        AuthResponse resp = auth.login(req);
        auth.stampLastSeenIp(resp.user().id(), clientIp(servletReq));
        return resp;
    }

    @PostMapping("/verify-device")
    public AuthResponse verifyDevice(@Valid @RequestBody VerifyDeviceRequest req,
                                     HttpServletRequest servletReq) {
        AuthResponse resp = auth.verifyDevice(req);
        auth.stampLastSeenIp(resp.user().id(), clientIp(servletReq));
        return resp;
    }

    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest req) {
        return auth.refresh(req);
    }

    @PostMapping("/resend-otp")
    public SignupResponse resendOtp(@Valid @RequestBody ResendOtpRequest req) {
        return auth.resendOtp(req);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest req) {
        auth.logout(req.refreshToken());
        return ResponseEntity.noContent().build();
    }


    @ExceptionHandler(AccountLockedException.class)
    public ResponseEntity<Map<String, String>> handleLocked(AccountLockedException e) {
        return ResponseEntity.status(423).body(Map.of(
                "error", "account_locked",
                "message", e.getMessage()));
    }

    @ExceptionHandler(DeviceVerificationRequiredException.class)
    public ResponseEntity<Map<String, String>> handleDevice(DeviceVerificationRequiredException e) {
        return ResponseEntity.status(428).body(Map.of(
                "error", "device_verification_required",
                "message", e.getMessage()));
    }

    private static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        return req.getRemoteAddr();
    }
}
