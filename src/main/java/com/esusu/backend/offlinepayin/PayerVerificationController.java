package com.esusu.backend.offlinepayin;

import com.esusu.backend.webhook.WebhookSignatureVerifier;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Monnify callback for offline payer verification.
 *
 * <p>Monnify calls this endpoint synchronously when a Moniepoint agent's
 * terminal needs to identify a payer for one of our Offline Products.
 * Request body from Monnify:
 * <pre>{@code
 *   { "productCode": "P10101", "paymentRecipientId": "LAHRAY101" }
 * }</pre>
 *
 * <p>Expected response wire format (per Monnify docs):
 * <pre>{@code
 *   {
 *     "responseCode":                "00",
 *     "responseMessage":             "User details retrieved successfully.",
 *     "paymentRecipientId":          "LAHRAY101",
 *     "paymentRecipientDescription": "DAMILARE OGUNNAIKE SAMUEL"
 *   }
 * }</pre>
 * For a MERCHANT_INVOICE product type, {@code amount} is included so
 * the terminal knows how much to collect.
 *
 * <p><b>Security:</b> raw {@code byte[]} body per bug #14, HMAC-SHA512
 * validated against the same secret used for regular webhooks (via
 * {@link WebhookSignatureVerifier}). If the signature is missing or
 * invalid, we still return HTTP 200 with a {@code "01"} response code
 * — replying 4xx would send Monnify into a retry storm.
 *
 * <p><b>Public path:</b> this route must be whitelisted in
 * {@code SecurityConfig.PUBLIC_PATHS} alongside the existing
 * {@code /api/v1/webhooks/monnify}.
 */
@RestController
@RequestMapping("/api/v1/monnify")
@Profile("!test")
public class PayerVerificationController {

    private static final Logger log = LoggerFactory.getLogger(PayerVerificationController.class);
    private static final String SIGNATURE_HEADER = "monnify-signature";

    private final OfflinePayinService service;
    private final WebhookSignatureVerifier signatureVerifier;
    private final ObjectMapper objectMapper;

    public PayerVerificationController(OfflinePayinService service,
                                       WebhookSignatureVerifier signatureVerifier,
                                       ObjectMapper objectMapper) {
        this.service = service;
        this.signatureVerifier = signatureVerifier;
        this.objectMapper = objectMapper;
    }

    @PostMapping(
            path = "/payer-verification",
            consumes = MediaType.ALL_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> verify(
            @RequestBody(required = false) byte[] rawBody,
            @RequestHeader(name = SIGNATURE_HEADER, required = false) String signature,
            HttpServletRequest request) {

        int len = rawBody == null ? 0 : rawBody.length;
        log.info("Payer verification received bytes={} sig_present={} sourceIp={}",
                len, signature != null, request.getRemoteAddr());

        // Always return 200 with a Monnify-formatted response — never 4xx
        // or 5xx to Monnify's callback, or they retry aggressively.
        if (rawBody == null || rawBody.length == 0) {
            return ok(errorResponse(null, "Empty request body"));
        }
        if (signature == null || signature.isBlank() || !signatureVerifier.verify(rawBody, signature)) {
            log.warn("Payer verification signature INVALID — rejecting");
            return ok(errorResponse(null, "Signature verification failed"));
        }

        VerifyRequest req;
        try {
            req = objectMapper.readValue(rawBody, VerifyRequest.class);
        } catch (Exception e) {
            log.warn("Payer verification body unparseable: {}", e.getMessage());
            return ok(errorResponse(null, "Unparseable request"));
        }

        if (req.productCode() == null || req.paymentRecipientId() == null) {
            return ok(errorResponse(req.paymentRecipientId(),
                    "productCode and paymentRecipientId are required"));
        }

        Optional<OfflinePaymentToken> maybe = service.resolveForVerification(
                req.productCode(), req.paymentRecipientId());
        if (maybe.isEmpty()) {
            log.info("Payer verification: unknown recipient product={} recipient={}",
                    req.productCode(), req.paymentRecipientId());
            return ok(errorResponse(req.paymentRecipientId(), "Unknown recipient"));
        }
        OfflinePaymentToken token = maybe.get();
        if (token.getStatus() != OfflinePaymentTokenStatus.PENDING) {
            log.info("Payer verification: token {} not PENDING (status={})",
                    token.getId(), token.getStatus());
            return ok(errorResponse(req.paymentRecipientId(),
                    "Token " + token.getStatus().name().toLowerCase()));
        }
        if (token.getExpiryDate() != null
                && token.getExpiryDate().isBefore(java.time.Instant.now())) {
            log.info("Payer verification: token {} expired", token.getId());
            return ok(errorResponse(req.paymentRecipientId(), "Token expired"));
        }

        Map<String, Object> resp = new HashMap<>();
        resp.put("responseCode", "00");
        resp.put("responseMessage", "User details retrieved successfully.");
        resp.put("paymentRecipientId", token.getPaymentRecipientId());
        resp.put("paymentRecipientDescription", token.getPaymentRecipientDescription());
        // Monnify docs say amount is echoed back for MERCHANT_INVOICE
        // product type. We include it whenever we have one on the token
        // (Fixed products carry an amount; Variable products don't) —
        // Monnify tolerates the extra field on non-invoice products.
        if (token.getAmount() != null) {
            resp.put("amount", token.getAmount());
        }
        log.info("Payer verification OK tokenId={} recipient={}",
                token.getId(), token.getPaymentRecipientId());
        return ok(resp);
    }

    private static Map<String, Object> errorResponse(String recipientId, String message) {
        Map<String, Object> r = new HashMap<>();
        r.put("responseCode", "01");
        r.put("responseMessage", message);
        if (recipientId != null) r.put("paymentRecipientId", recipientId);
        return r;
    }

    private static ResponseEntity<Map<String, Object>> ok(Map<String, Object> body) {
        return ResponseEntity.ok(body);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VerifyRequest(String productCode, String paymentRecipientId, BigDecimal amount) {
    }
}
