package com.esusu.backend.common;

import com.esusu.backend.auth.AuthenticationFailedException;
import com.esusu.backend.bill.BillPaymentOperationException;
import com.esusu.backend.bulkpayout.BulkPayoutOperationException;
import com.esusu.backend.contribution.ContributionOperationException;
import com.esusu.backend.invoice.InvoiceOperationException;
import com.esusu.backend.mandate.MandateOperationException;
import com.esusu.backend.offlinepayin.OfflinePayinOperationException;
import com.esusu.backend.paymentlink.PaymentLinkOperationException;
import com.esusu.backend.refund.RefundOperationException;
import com.esusu.backend.savedcard.SavedCardOperationException;
import com.esusu.backend.subaccount.SubAccountOperationException;
import com.esusu.backend.group.GroupOperationException;
import com.esusu.backend.kyc.KycVerificationFailedException;
import com.esusu.backend.loan.LoanOperationException;
import com.esusu.backend.monnify.MonnifyApiException;
import com.esusu.backend.monnify.MonnifyAuthException;
import com.esusu.backend.payout.PayoutOperationException;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;


@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AuthenticationFailedException.class)
    public ResponseEntity<Map<String, Object>> onAuthFailure(AuthenticationFailedException e) {
        log.info("Auth failure: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                "error", "unauthorized",
                "message", e.getMessage()
        ));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> onAccessDenied(AccessDeniedException e) {
        log.info("Access denied: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "kyc_tier_required",
                "message", "This action needs a higher KYC verification level. "
                        + "Complete your KYC on the Profile page. "
                        + "If you've already done so, log out and log back in to refresh your permissions."
        ));
    }

    @ExceptionHandler(KycVerificationFailedException.class)
    public ResponseEntity<Map<String, Object>> onKycFailure(KycVerificationFailedException e) {
        log.info("KYC failure: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(Map.of(
                "error", "kyc_verification_failed",
                "message", e.getMessage()
        ));
    }

    @ExceptionHandler(GroupOperationException.class)
    public ResponseEntity<Map<String, Object>> onGroupOperation(GroupOperationException e) {
        // "Group not found" is a specific message the service uses to hide
        // private groups from non-members. Map that specific case to 404
        // so the client sees a clean not-found, and everything else to 422
        // (business-rule violation).
        String msg = e.getMessage();
        HttpStatus status = "Group not found".equals(msg) || "No such membership".equals(msg)
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Group operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "group_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(ContributionOperationException.class)
    public ResponseEntity<Map<String, Object>> onContributionOperation(ContributionOperationException e) {
        // Same not-found-vs-rejection split as GroupOperationException:
        // "not found" messages return 404 (hides existence from non-members),
        // everything else is 422 (business-rule violation).
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Contribution operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "contribution_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(BillPaymentOperationException.class)
    public ResponseEntity<Map<String, Object>> onBillPaymentOperation(BillPaymentOperationException e) {
        // Same 404-hides-existence rule the other domain handlers use.
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Bill-payment operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "bill_payment_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(MandateOperationException.class)
    public ResponseEntity<Map<String, Object>> onMandateOperation(MandateOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Mandate operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "mandate_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(InvoiceOperationException.class)
    public ResponseEntity<Map<String, Object>> onInvoiceOperation(InvoiceOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Invoice operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "invoice_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(PaymentLinkOperationException.class)
    public ResponseEntity<Map<String, Object>> onPaymentLinkOperation(PaymentLinkOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Payment link operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "payment_link_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(RefundOperationException.class)
    public ResponseEntity<Map<String, Object>> onRefundOperation(RefundOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Refund operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "refund_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(BulkPayoutOperationException.class)
    public ResponseEntity<Map<String, Object>> onBulkPayoutOperation(BulkPayoutOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Bulk payout operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "bulk_payout_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(SavedCardOperationException.class)
    public ResponseEntity<Map<String, Object>> onSavedCardOperation(SavedCardOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Saved card operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "saved_card_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(SubAccountOperationException.class)
    public ResponseEntity<Map<String, Object>> onSubAccountOperation(SubAccountOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Sub-account operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "sub_account_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(OfflinePayinOperationException.class)
    public ResponseEntity<Map<String, Object>> onOfflinePayinOperation(OfflinePayinOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Offline pay-in operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "offline_payin_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(PayoutOperationException.class)
    public ResponseEntity<Map<String, Object>> onPayoutOperation(PayoutOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Payout operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "payout_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(LoanOperationException.class)
    public ResponseEntity<Map<String, Object>> onLoanOperation(LoanOperationException e) {
        String msg = e.getMessage();
        HttpStatus status = msg != null && msg.endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.UNPROCESSABLE_ENTITY;
        log.info("Loan operation rejected ({}): {}", status.value(), msg);
        return ResponseEntity.status(status).body(Map.of(
                "error", status == HttpStatus.NOT_FOUND ? "not_found" : "loan_operation_rejected",
                "message", msg
        ));
    }

    @ExceptionHandler(MonnifyAuthException.class)
    public ResponseEntity<Map<String, Object>> onMonnifyAuth(MonnifyAuthException e) {
        log.error("Monnify auth failure surfaced to client: {}", e.getMessage(), e);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of(
                "error", "upstream_unavailable",
                "message", "Payment provider is temporarily unavailable — please try again."
        ));
    }

    @ExceptionHandler(MonnifyApiException.class)
    public ResponseEntity<Map<String, Object>> onMonnifyApi(MonnifyApiException e) {
        log.warn("Monnify API failure surfaced to client: status={} body={}",
                e.getStatus(), e.getResponseBody());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of(
                "error", "upstream_error",
                "message", "Payment provider returned an error — please try again."
        ));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> onValidationError(MethodArgumentNotValidException e) {
        Map<String, String> fieldErrors = e.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        fe -> fe.getField(),
                        fe -> fe.getDefaultMessage() == null ? "invalid" : fe.getDefaultMessage(),
                        (a, b) -> a  // dedupe on collision
                ));
        Map<String, Object> body = new HashMap<>();
        body.put("error", "validation_failed");
        body.put("fields", fieldErrors);
        return ResponseEntity.badRequest().body(body);
    }
}
