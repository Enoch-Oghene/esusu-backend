package com.esusu.backend.monnify;

import com.esusu.backend.common.correlation.CorrelationConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.StreamUtils;

/**
 * Logs every outbound Monnify request and response with two guarantees
 * required by the spec (§2):
 *
 * <ol>
 *   <li><b>Correlation ID propagation.</b> Reads the current inbound
 *       request's ID from {@link MDC} and stamps it on the outbound call
 *       via {@link CorrelationConstants#HEADER_NAME}, so partner-side
 *       correlation is possible if Monnify starts echoing it.</li>
 *   <li><b>Secret redaction.</b> {@code Authorization} headers are never
 *       written to logs verbatim — only the scheme ({@code Basic} /
 *       {@code Bearer}) is preserved.</li>
 * </ol>
 *
 * <p>The response body is buffered and logged truncated to
 * {@link #MAX_BODY_LOG_CHARS}. Buffering is safe here because
 * {@code BufferingClientHttpRequestFactory} wraps the underlying factory,
 * so calling {@code getBody()} on the response does not consume it for
 * downstream deserialization.
 */
public class MonnifyLoggingInterceptor implements ClientHttpRequestInterceptor {

    private static final Logger log = LoggerFactory.getLogger(MonnifyLoggingInterceptor.class);

    /** Cap on how many chars of a response body we write to logs. Keeps logs bounded and PII exposure limited. */
    private static final int MAX_BODY_LOG_CHARS = 1000;

    @Override
    public ClientHttpResponse intercept(HttpRequest request,
                                        byte[] body,
                                        ClientHttpRequestExecution execution) throws IOException {

        // Propagate the inbound correlation ID onto the outbound call.
        String correlationId = MDC.get(CorrelationConstants.MDC_KEY);
        if (correlationId != null && !correlationId.isBlank()) {
            request.getHeaders().set(CorrelationConstants.HEADER_NAME, correlationId);
        }

        long start = System.currentTimeMillis();
        String method = request.getMethod().name();
        String uri = request.getURI().toString();

        log.info("Monnify request  → {} {}  auth={}", method, uri, redactAuth(request.getHeaders()));

        try {
            ClientHttpResponse response = execution.execute(request, body);
            long elapsed = System.currentTimeMillis() - start;

            String responseBody = readBodySafely(response);
            log.info("Monnify response ← {} {} ({} ms) body={}",
                    response.getStatusCode().value(),
                    method + " " + uri,
                    elapsed,
                    truncate(responseBody));
            return response;

        } catch (IOException | RuntimeException e) {
            long elapsed = System.currentTimeMillis() - start;
            log.warn("Monnify request failed → {} {} ({} ms): {}", method, uri, elapsed, e.getMessage());
            throw e;
        }
    }

    /**
     * Returns just the auth scheme ({@code Basic} / {@code Bearer}),
     * dropping the credential material. Callers that don't set an
     * Authorization header get {@code none}.
     */
    private static String redactAuth(HttpHeaders headers) {
        String auth = headers.getFirst(HttpHeaders.AUTHORIZATION);
        if (auth == null || auth.isBlank()) {
            return "none";
        }
        int space = auth.indexOf(' ');
        return (space > 0 ? auth.substring(0, space) : "opaque") + " <redacted>";
    }

    private static String readBodySafely(ClientHttpResponse response) {
        try {
            byte[] bytes = StreamUtils.copyToByteArray(response.getBody());
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "<unreadable: " + e.getMessage() + ">";
        }
    }

    private static String truncate(String body) {
        if (body == null) return "";
        if (body.length() <= MAX_BODY_LOG_CHARS) return body;
        return body.substring(0, MAX_BODY_LOG_CHARS) + "…(" + (body.length() - MAX_BODY_LOG_CHARS) + " more)";
    }
}
