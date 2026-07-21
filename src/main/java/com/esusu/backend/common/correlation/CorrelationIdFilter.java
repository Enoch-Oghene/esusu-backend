package com.esusu.backend.common.correlation;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String correlationId = extractOrGenerate(request);
        MDC.put(CorrelationConstants.MDC_KEY, correlationId);
        response.setHeader(CorrelationConstants.HEADER_NAME, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(CorrelationConstants.MDC_KEY);
        }
    }

    private String extractOrGenerate(HttpServletRequest request) {
        String supplied = request.getHeader(CorrelationConstants.HEADER_NAME);
        if (supplied != null && !supplied.isBlank()) {
            // Trim to a reasonable ceiling to keep log lines bounded and
            // stop malicious clients from stuffing giant strings into MDC.
            return supplied.length() > 128 ? supplied.substring(0, 128) : supplied;
        }
        // Short UUID prefix — enough entropy for correlation, short enough
        // to keep log lines readable.
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
