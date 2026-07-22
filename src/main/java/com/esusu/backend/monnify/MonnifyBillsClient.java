package com.esusu.backend.monnify;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Thin wrapper over Monnify's <b>Bills Payment</b> endpoints (Cheat Sheet §5:
 * Value Added Services).
 *
 * <p>Bills Payment is a three-phase workflow — Discovery → Validation → Vending
 * — that maps 1:1 onto the six methods below:
 * <ol>
 *   <li>{@link #listCategories()} — biller categories (ELECTRICITY, DATA, …)</li>
 *   <li>{@link #listBillers(String)} — billers within a category (e.g. IKEDC)</li>
 *   <li>{@link #listProducts(String)} — products offered by a biller (e.g. Prepaid Meter)</li>
 *   <li>{@link #validateCustomer(String, String)} — validates meter number / phone / decoder ID;
 *       response tells us whether the product needs a {@code validationReference} passed to vend</li>
 *   <li>{@link #vend(String, String, java.math.BigDecimal, String, String, String)} — executes the payment</li>
 *   <li>{@link #requery(String)} — status check for IN_PROGRESS vends</li>
 * </ol>
 *
 * <p><b>Activation note:</b> Bills Payment is not enabled by default on
 * Monnify sandbox merchants. Per the Cheat Sheet, the merchant must
 * email {@code integration-support@monnify.com} to have it enabled. If
 * calls return {@code 403} or {@code responseCode="99"} with a
 * "not-activated" message, that's the issue — the code itself is
 * correct.
 *
 * <p>Amount rescaling: 2-decimal precision to match Monnify's numeric
 * validation. Same rationale as {@link MonnifyCheckoutClient} and
 * {@link MonnifyDisbursementClient}.
 *
 * <p>Profile-scoped to {@code sandbox} / {@code live}; the {@code local}
 * profile uses {@code LocalMonnifyBillsClient} which returns a canned
 * biller catalog so the wizard flow is exerciseable without real
 * Monnify credentials.
 */
@Component
@Profile({"sandbox", "live"})
public class MonnifyBillsClient {

    private static final Logger log = LoggerFactory.getLogger(MonnifyBillsClient.class);

    private static final String PATH_CATEGORIES        = "/api/v1/vas/bills-payment/biller-categories";
    private static final String PATH_BILLERS           = "/api/v1/vas/bills-payment/billers";
    private static final String PATH_PRODUCTS          = "/api/v1/vas/bills-payment/biller-products";
    private static final String PATH_VALIDATE_CUSTOMER = "/api/v1/vas/bills-payment/validate-customer";
    private static final String PATH_VEND              = "/api/v1/vas/bills-payment/vend";
    private static final String PATH_REQUERY           = "/api/v1/vas/bills-payment/requery";

    private final MonnifyApiClient api;
    @SuppressWarnings("unused") // reserved for future config-driven contract routing
    private final MonnifyProperties props;

    public MonnifyBillsClient(MonnifyApiClient api, MonnifyProperties props) {
        this.api = api;
        this.props = props;
    }

    // -------------------------------------------------------------------------
    // Discovery
    // -------------------------------------------------------------------------

    /** All biller categories (ELECTRICITY, DATA, AIRTIME, CABLE_TV, …). */
    public CategoriesEnvelope listCategories() {
        log.info("Bills categories list");
        // The catalog fits comfortably in one page — we request size 50 so
        // callers don't have to paginate for the common case.
        return api.get(PATH_CATEGORIES + "?size=50&page=1", CategoriesEnvelope.class);
    }

    /** Billers within a category. {@code categoryCode} is nullable for the full list. */
    public BillersEnvelope listBillers(String categoryCode) {
        StringBuilder uri = new StringBuilder(PATH_BILLERS).append("?size=100&page=1");
        if (categoryCode != null && !categoryCode.isBlank()) {
            uri.append("&category_code=").append(categoryCode);
        }
        log.info("Bills billers list categoryCode={}", categoryCode);
        return api.get(uri.toString(), BillersEnvelope.class);
    }

    /** Products offered by a specific biller. {@code billerCode} is required by Monnify. */
    public ProductsEnvelope listProducts(String billerCode) {
        String uri = PATH_PRODUCTS + "?size=100&page=1&biller_code=" + billerCode;
        log.info("Bills products list billerCode={}", billerCode);
        return api.get(uri, ProductsEnvelope.class);
    }

    // -------------------------------------------------------------------------
    // Validation
    // -------------------------------------------------------------------------

    /**
     * Validates a customer identifier (meter number / phone / decoder) for
     * the chosen product. Response's {@code vendInstruction.requireValidationRef}
     * tells the caller whether to include the returned {@code validationReference}
     * on the follow-up vend call.
     */
    public ValidateCustomerEnvelope validateCustomer(String productCode, String customerId) {
        Map<String, Object> body = new HashMap<>();
        body.put("productCode", productCode);
        body.put("customerId", customerId);

        log.info("Bills validate customer productCode={} customerId={}", productCode, customerId);
        return api.post(PATH_VALIDATE_CUSTOMER, body, ValidateCustomerEnvelope.class);
    }

    // -------------------------------------------------------------------------
    // Vending
    // -------------------------------------------------------------------------

    /**
     * Executes the bill payment. Include {@code validationReference} only
     * if the earlier validate call returned {@code requireValidationRef=true};
     * pass {@code null} otherwise and it's omitted from the request body.
     *
     * @param productCode         Monnify product code (from products list)
     * @param customerId          the payer target (meter / phone / decoder)
     * @param amount              NGN, rescaled to 2 decimals for Monnify's validation
     * @param validationReference nullable; required only when validate said so
     * @param emailAddress        customer email for the biller receipt
     * @param vendReference       our merchant-supplied idempotency key
     */
    public VendEnvelope vend(String productCode,
                             String customerId,
                             BigDecimal amount,
                             String validationReference,
                             String emailAddress,
                             String vendReference) {
        Map<String, Object> body = new HashMap<>();
        body.put("productCode", productCode);
        body.put("customerId", customerId);
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP));
        body.put("emailAddress", emailAddress);
        body.put("vendReference", vendReference);
        // Per the docs: include validationReference ONLY when it was
        // returned by validate-customer. Sending an empty/null on
        // OPEN-price products can trigger a 400.
        if (validationReference != null && !validationReference.isBlank()) {
            body.put("validationReference", validationReference);
        }

        log.info("Bills vend productCode={} customerId={} amount={} vendReference={}",
                productCode, customerId, amount, vendReference);
        return api.post(PATH_VEND, body, VendEnvelope.class);
    }

    /**
     * Status check for a previously-initiated vend. Used when the
     * initial vend returns {@code IN_PROGRESS} — this endpoint does not
     * re-charge, it only confirms the terminal status.
     */
    public VendEnvelope requery(String vendReference) {
        String uri = PATH_REQUERY + "?reference=" + vendReference;
        log.info("Bills requery vendReference={}", vendReference);
        return api.get(uri, VendEnvelope.class);
    }

    // -------------------------------------------------------------------------
    // Response envelopes
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CategoriesEnvelope(boolean requestSuccessful,
                                     String responseMessage,
                                     String responseCode,
                                     CategoriesBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record CategoriesBody(List<Category> content,
                                     Integer totalElements,
                                     Integer size,
                                     Integer number) {
        }

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record Category(String code, String name) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BillersEnvelope(boolean requestSuccessful,
                                  String responseMessage,
                                  String responseCode,
                                  BillersBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record BillersBody(List<Biller> content,
                                  Integer totalElements,
                                  Integer size,
                                  Integer number) {
        }

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record Biller(String code,
                             String name,
                             List<CategoryRef> categories) {
        }

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record CategoryRef(String code, String name) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProductsEnvelope(boolean requestSuccessful,
                                   String responseMessage,
                                   String responseCode,
                                   ProductsBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record ProductsBody(List<Product> content,
                                   Integer totalElements,
                                   Integer size,
                                   Integer number) {
        }

        /**
         * {@code priceType} is either {@code "OPEN"} (customer types any amount,
         * e.g. airtime) or {@code "FIXED"} (biller-set price, e.g. a data bundle).
         * When {@code FIXED}, {@code price} is set and the caller must send
         * exactly that amount to vend.
         */
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record Product(String code,
                              String name,
                              String priceType,
                              BigDecimal price,
                              BigDecimal minAmount,
                              BigDecimal maxAmount) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ValidateCustomerEnvelope(boolean requestSuccessful,
                                           String responseMessage,
                                           String responseCode,
                                           ValidateBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record ValidateBody(String customerName,
                                   String priceType,
                                   BigDecimal price,
                                   VendInstruction vendInstruction) {
        }

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record VendInstruction(boolean requireValidationRef,
                                      String validationReference) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VendEnvelope(boolean requestSuccessful,
                               String responseMessage,
                               String responseCode,
                               VendBody responseBody) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record VendBody(String vendReference,
                               String transactionReference,
                               /** SUCCESS / FAILED / IN_PROGRESS */
                               String vendStatus,
                               /** Human-readable status; also holds the delivery token / voucher for airtime, prepaid meters, etc. */
                               String description,
                               BigDecimal vendAmount,
                               BigDecimal payableAmount,
                               BigDecimal commission,
                               String customerId,
                               String productCode,
                               String productName,
                               String billerCode,
                               String billerName) {
        }
    }
}
