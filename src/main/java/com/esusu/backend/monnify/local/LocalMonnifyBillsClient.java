package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyBillsClient;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * No-op stub for the {@code local} profile. Returns a curated fake
 * catalog covering all four {@code BillerType}s so the bill-payment
 * wizard flow works end-to-end locally without hitting Monnify sandbox
 * (which requires a per-merchant activation email — see
 * {@link MonnifyBillsClient} javadoc).
 *
 * <p>The catalog intentionally uses realistic biller / product codes
 * so the {@code BillPaymentService} state machine gets exercised with
 * a mix of {@code priceType=OPEN} (airtime) and {@code priceType=FIXED}
 * (data bundles, cable subs) products — and one product that requires
 * a validation reference (electricity prepaid meter), one that doesn't.
 *
 * <p>Extends the real client and returns canned envelopes; the {@code null}
 * arguments to {@code super} are fine because we override every public
 * method — bug #20 in the handoff explains why the extension is
 * necessary (Spring won't otherwise wire a bean for the sandbox client
 * when running under {@code local}).
 */
@Component
@Profile("local")
public class LocalMonnifyBillsClient extends MonnifyBillsClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyBillsClient.class);

    // Test IDs that mirror the shapes real Monnify products use.
    // Electricity requires validation ref; airtime does not.
    static final String LOCAL_METER_REQUIRING_VALIDATION = "1111111111";
    static final String FAKE_TXN_PREFIX = "LOCAL-BILL-";

    public LocalMonnifyBillsClient() {
        super(null, null);
        log.info("[LocalMonnifyStub] bills client active");
    }

    @Override
    public CategoriesEnvelope listCategories() {
        List<CategoriesEnvelope.Category> content = List.of(
                new CategoriesEnvelope.Category("ELECTRICITY", "ELECTRICITY"),
                new CategoriesEnvelope.Category("AIRTIME",     "AIRTIME"),
                new CategoriesEnvelope.Category("DATA",        "DATA"),
                new CategoriesEnvelope.Category("CABLE_TV",    "CABLE_TV")
        );
        return new CategoriesEnvelope(true, "success", "0",
                new CategoriesEnvelope.CategoriesBody(content, content.size(), content.size(), 1));
    }

    @Override
    public BillersEnvelope listBillers(String categoryCode) {
        // A curated, small set per category so a UI can render without hitting real Monnify.
        List<BillersEnvelope.Biller> all = List.of(
                biller("IKEDC",       "IKEDC",       "ELECTRICITY"),
                biller("EKEDC",       "EKEDC",       "ELECTRICITY"),
                biller("MTN",         "MTN",         "AIRTIME"),
                biller("AIRTEL",      "AIRTEL",      "AIRTIME"),
                biller("GLO",         "GLO",         "AIRTIME"),
                biller("MTN-DATA",    "MTN Data",    "DATA"),
                biller("AIRTEL-DATA", "Airtel Data", "DATA"),
                biller("DSTV",        "DSTV",        "CABLE_TV"),
                biller("GOTV",        "GOTV",        "CABLE_TV")
        );
        List<BillersEnvelope.Biller> filtered = categoryCode == null || categoryCode.isBlank()
                ? all
                : all.stream()
                        .filter(b -> b.categories().stream().anyMatch(c -> c.code().equalsIgnoreCase(categoryCode)))
                        .toList();
        return new BillersEnvelope(true, "success", "0",
                new BillersEnvelope.BillersBody(filtered, filtered.size(), filtered.size(), 1));
    }

    @Override
    public ProductsEnvelope listProducts(String billerCode) {
        List<ProductsEnvelope.Product> content = switch (billerCode) {
            case "IKEDC", "EKEDC" -> List.of(
                    // OPEN price: the customer types how much they want to top up.
                    // In real Monnify, prepaid meter validation returns
                    // requireValidationRef=true.
                    new ProductsEnvelope.Product(billerCode + "-PREPAID", billerCode + " Prepaid Meter",
                            "OPEN", null, new BigDecimal("500.00"), new BigDecimal("50000.00")),
                    new ProductsEnvelope.Product(billerCode + "-POSTPAID", billerCode + " Postpaid",
                            "OPEN", null, new BigDecimal("500.00"), new BigDecimal("50000.00"))
            );
            case "MTN", "AIRTEL", "GLO" -> List.of(
                    new ProductsEnvelope.Product(billerCode + "-AIRTIME", billerCode + " Mobile Top-up",
                            "OPEN", null, new BigDecimal("50.00"), new BigDecimal("10000.00"))
            );
            case "MTN-DATA" -> List.of(
                    new ProductsEnvelope.Product("MTN-1GB-1D",  "MTN 1GB (1 day)",    "FIXED", new BigDecimal("350.00"),  null, null),
                    new ProductsEnvelope.Product("MTN-2GB-7D",  "MTN 2GB (7 days)",   "FIXED", new BigDecimal("1500.00"), null, null),
                    new ProductsEnvelope.Product("MTN-10GB-30D","MTN 10GB (30 days)", "FIXED", new BigDecimal("5500.00"), null, null)
            );
            case "AIRTEL-DATA" -> List.of(
                    new ProductsEnvelope.Product("AIRTEL-1GB-1D",  "Airtel 1GB (1 day)",    "FIXED", new BigDecimal("350.00"),  null, null),
                    new ProductsEnvelope.Product("AIRTEL-4GB-30D", "Airtel 4GB (30 days)",  "FIXED", new BigDecimal("2500.00"), null, null)
            );
            case "DSTV" -> List.of(
                    new ProductsEnvelope.Product("DSTV-COMPACT",  "DSTV Compact",  "FIXED", new BigDecimal("15700.00"), null, null),
                    new ProductsEnvelope.Product("DSTV-PREMIUM",  "DSTV Premium",  "FIXED", new BigDecimal("37000.00"), null, null)
            );
            case "GOTV" -> List.of(
                    new ProductsEnvelope.Product("GOTV-MAX",    "GOTV Max",     "FIXED", new BigDecimal("6200.00"), null, null),
                    new ProductsEnvelope.Product("GOTV-JOLLI",  "GOTV Jolli",   "FIXED", new BigDecimal("4150.00"), null, null)
            );
            default -> List.of();
        };
        return new ProductsEnvelope(true, "success", "0",
                new ProductsEnvelope.ProductsBody(content, content.size(), content.size(), 1));
    }

    @Override
    public ValidateCustomerEnvelope validateCustomer(String productCode, String customerId) {
        // Electricity prepaid → requires validation ref; everything else doesn't.
        boolean requiresRef = productCode != null && productCode.contains("PREPAID");
        String customerName;
        if (productCode != null && productCode.startsWith("DSTV") || (productCode != null && productCode.startsWith("GOTV"))) {
            customerName = "Local Stub Subscriber";
        } else if (productCode != null && productCode.contains("PREPAID")) {
            customerName = "Local Stub Meter-Holder";
        } else {
            // Airtime / data: Monnify returns the raw MSISDN with a "+234" prefix.
            customerName = "+234" + (customerId == null ? "" : customerId.replaceFirst("^0", ""));
        }

        String validationRef = requiresRef
                ? "LOCAL-VREF-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase()
                : null;

        ValidateCustomerEnvelope.VendInstruction instruction =
                new ValidateCustomerEnvelope.VendInstruction(requiresRef, validationRef);

        ValidateCustomerEnvelope.ValidateBody body = new ValidateCustomerEnvelope.ValidateBody(
                customerName,
                requiresRef ? "OPEN" : "OPEN",
                null,
                instruction
        );
        log.info("[LocalMonnifyStub] validateCustomer productCode={} customerId={} requiresRef={}",
                productCode, customerId, requiresRef);
        return new ValidateCustomerEnvelope(true, "success", "0", body);
    }

    @Override
    public VendEnvelope vend(String productCode,
                             String customerId,
                             BigDecimal amount,
                             String validationReference,
                             String emailAddress,
                             String vendReference) {
        BigDecimal safeAmount = amount == null ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP);
        // Simulate a 1.5% commission Monnify might return (per real docs).
        BigDecimal commission = safeAmount.multiply(new BigDecimal("0.015")).setScale(2, RoundingMode.HALF_UP);
        BigDecimal payable = safeAmount.add(commission);

        String txnRef = FAKE_TXN_PREFIX + vendReference;
        String description = describeDelivery(productCode, safeAmount);

        VendEnvelope.VendBody body = new VendEnvelope.VendBody(
                vendReference,
                txnRef,
                "SUCCESS",
                description,
                safeAmount,
                payable,
                commission,
                customerId,
                productCode,
                "Local Stub Product " + productCode,
                "LOCAL-BILLER",
                "Local Stub Biller"
        );
        log.info("[LocalMonnifyStub] vend productCode={} amount={} vendReference={} -> SUCCESS",
                productCode, amount, vendReference);
        return new VendEnvelope(true, "success", "0", body);
    }

    @Override
    public VendEnvelope requery(String vendReference) {
        // Return SUCCESS deterministically — we don't simulate IN_PROGRESS locally.
        log.info("[LocalMonnifyStub] requery vendReference={} -> SUCCESS", vendReference);
        return new VendEnvelope(true, "success", "0",
                new VendEnvelope.VendBody(
                        vendReference, FAKE_TXN_PREFIX + vendReference, "SUCCESS",
                        "Local Stub — retrospective success", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        "", "", "", "LOCAL-BILLER", "Local Stub Biller"));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static BillersEnvelope.Biller biller(String code, String name, String categoryCode) {
        return new BillersEnvelope.Biller(code, name,
                List.of(new BillersEnvelope.CategoryRef(categoryCode, categoryCode)));
    }

    private static String describeDelivery(String productCode, BigDecimal amount) {
        if (productCode == null) return "Vend successful";
        if (productCode.contains("PREPAID")) {
            // Prepaid meters return a 20-digit token, formatted 4x5 groups.
            long a = ThreadLocalRandom.current().nextLong(1000, 10000);
            long b = ThreadLocalRandom.current().nextLong(10000, 100000);
            long c = ThreadLocalRandom.current().nextLong(10000, 100000);
            long d = ThreadLocalRandom.current().nextLong(10000, 100000);
            long e = ThreadLocalRandom.current().nextLong(10000, 100000);
            return String.format("Token: %04d-%05d-%05d-%05d-%05d (units for ₦%s)",
                    a, b, c, d, e, amount);
        }
        if (productCode.contains("AIRTIME")) {
            return "Airtime credit of ₦" + amount + " delivered";
        }
        if (productCode.contains("DATA")) {
            return "Data bundle activated";
        }
        return "Vend successful";
    }
}
