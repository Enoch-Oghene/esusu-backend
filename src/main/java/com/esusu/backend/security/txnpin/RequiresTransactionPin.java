package com.esusu.backend.security.txnpin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a service method as requiring the caller's transaction PIN
 * (Phase 11 §12). The {@link TransactionPinAspect} intercepts every
 * call to an annotated method and verifies the {@code X-Transaction-Pin}
 * header on the current HTTP request against the user's stored hash.
 *
 * <p>Failure modes surfaced by the aspect (mapped to HTTP status in
 * {@link TransactionPinExceptionHandler}):
 * <ul>
 *   <li>Caller has no PIN set — 428 Precondition Required.</li>
 *   <li>Header missing on request — 401 Unauthorized (with a specific
 *       error code so the client can prompt the user for the PIN).</li>
 *   <li>Header value doesn't match — 401 Unauthorized. Also increments
 *       a per-user PIN-attempt counter (Redis) with lockout after N
 *       failures, using the same {@code LoginAttemptService} shape.</li>
 * </ul>
 *
 * <p>Applied to state-changing actions that move money:
 * {@code PayoutService.execute}, {@code LoanService.disburse}, and any
 * future admin surface that triggers a Monnify disbursement.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiresTransactionPin {
}
