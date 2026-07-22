package com.esusu.backend.paymentlink;

import com.esusu.backend.paymentlink.dto.InitiatePayLinkCheckoutRequest;
import com.esusu.backend.paymentlink.dto.PublicPaymentLinkView;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * <b>Unauthenticated</b> endpoints backing the public payer page. The
 * URL prefix ({@code /api/v1/pay/**}) is whitelisted in
 * {@code SecurityConfig.PUBLIC_PATHS}. No {@code @PreAuthorize} here —
 * the whole point of a pay-link is that someone without an Esusu
 * account can open it and pay.
 *
 * <p>Any Payment Link exception this controller raises surfaces via
 * the global handler; "not found" errors return 404 without ever
 * confirming whether the slug existed.
 */
@RestController
@RequestMapping("/api/v1/pay")
@Profile("!test")
public class PublicPaymentLinkController {

    private final PaymentLinkService links;

    public PublicPaymentLinkController(PaymentLinkService links) {
        this.links = links;
    }

    /** Metadata for the payer page. */
    @GetMapping("/{slug}")
    public PublicPaymentLinkView get(@PathVariable String slug) {
        return links.getPublicView(slug);
    }

    /**
     * Initializes a Monnify checkout for a payer coming from this
     * link. Response body is intentionally minimal — only the
     * {@code checkoutUrl} that the browser should be redirected to.
     */
    @PostMapping("/{slug}/checkout")
    public Map<String, String> initiateCheckout(@PathVariable String slug,
                                                @Valid @RequestBody InitiatePayLinkCheckoutRequest req) {
        String checkoutUrl = links.initiateCheckoutForPayer(slug, req);
        return Map.of("checkoutUrl", checkoutUrl);
    }
}
