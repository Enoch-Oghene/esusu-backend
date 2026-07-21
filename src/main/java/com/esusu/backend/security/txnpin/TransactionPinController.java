package com.esusu.backend.security.txnpin;

import com.esusu.backend.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints for managing the caller's transaction PIN (Phase 11 §12).
 *
 * <ul>
 *   <li>{@code POST /api/v1/users/me/pin} — enrol first PIN.</li>
 *   <li>{@code POST /api/v1/users/me/pin/change} — rotate an existing PIN.</li>
 *   <li>{@code GET /api/v1/users/me/pin/status} — check whether a PIN
 *       is set (client uses this to decide whether to prompt for
 *       enrolment before the first payout).</li>
 * </ul>
 *
 * <p>Every endpoint requires an authenticated caller (the default
 * "anyRequest().authenticated()" rule in SecurityConfig applies).
 */
@RestController
@RequestMapping("/api/v1/users/me/pin")
@Profile("!test")
public class TransactionPinController {

    private final TransactionPinService pinService;

    public TransactionPinController(TransactionPinService pinService) {
        this.pinService = pinService;
    }

    @PostMapping("")
    public ResponseEntity<Map<String, String>> enrol(@AuthenticationPrincipal AuthenticatedUser me,
                                                     @Valid @RequestBody EnrolPinRequest req) {
        pinService.enrolPin(me.userId(), req.pin());
        return ResponseEntity.ok(Map.of("status", "enrolled"));
    }

    @PostMapping("/change")
    public ResponseEntity<Map<String, String>> change(@AuthenticationPrincipal AuthenticatedUser me,
                                                      @Valid @RequestBody ChangePinRequest req) {
        pinService.changePin(me.userId(), req.currentPin(), req.newPin());
        return ResponseEntity.ok(Map.of("status", "rotated"));
    }

    @org.springframework.web.bind.annotation.GetMapping("/status")
    public Map<String, Object> status(@AuthenticationPrincipal AuthenticatedUser me) {
        return Map.of("hasPin", pinService.hasPin(me.userId()));
    }

    // ------------------------------------------------------------------
    // Exception handlers — scoped to this controller. The aspect throws
    // TransactionPinException from anywhere in the app; the same handler
    // is duplicated onto controllers that host @RequiresTransactionPin
    // methods (PayoutController, LoanController) so the aspect's
    // failures surface consistently. See TransactionPinExceptionAdvice
    // for the @ControllerAdvice-wide version.
    // ------------------------------------------------------------------

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleValidation(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of(
                "error", "invalid_pin",
                "message", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleState(IllegalStateException e) {
        return ResponseEntity.status(409).body(Map.of(
                "error", "pin_conflict",
                "message", e.getMessage()));
    }

    // ------------------------------------------------------------------
    // DTOs
    // ------------------------------------------------------------------

    public record EnrolPinRequest(
            @NotBlank @Pattern(regexp = "^[0-9]{4,8}$") String pin
    ) {}

    public record ChangePinRequest(
            @NotBlank @Pattern(regexp = "^[0-9]{4,8}$") String currentPin,
            @NotBlank @Pattern(regexp = "^[0-9]{4,8}$") String newPin
    ) {}
}
