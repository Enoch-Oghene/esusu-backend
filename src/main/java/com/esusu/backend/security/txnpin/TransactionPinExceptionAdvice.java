package com.esusu.backend.security.txnpin;

import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Global handler for {@link TransactionPinException} so the aspect's
 * throws surface as the right HTTP status regardless of which
 * controller hosted the annotated method.
 *
 * <p>Status mapping:
 * <ul>
 *   <li>{@code NOT_SET} → 428 Precondition Required.</li>
 *   <li>{@code HEADER_MISSING} → 401 Unauthorized (with error code
 *       {@code transaction_pin_required}).</li>
 *   <li>{@code MISMATCH} → 401 Unauthorized.</li>
 *   <li>{@code LOCKED} → 423 Locked.</li>
 * </ul>
 */
@RestControllerAdvice
@Profile("!test")
public class TransactionPinExceptionAdvice {

    @ExceptionHandler(TransactionPinException.class)
    public ResponseEntity<Map<String, String>> handle(TransactionPinException e) {
        int status = switch (e.getReason()) {
            case NOT_SET -> 428;
            case HEADER_MISSING, MISMATCH -> 401;
            case LOCKED -> 423;
        };
        String errorCode = switch (e.getReason()) {
            case NOT_SET -> "transaction_pin_not_set";
            case HEADER_MISSING -> "transaction_pin_required";
            case MISMATCH -> "transaction_pin_invalid";
            case LOCKED -> "transaction_pin_locked";
        };
        return ResponseEntity.status(status).body(Map.of(
                "error", errorCode,
                "message", e.getMessage()));
    }
}
