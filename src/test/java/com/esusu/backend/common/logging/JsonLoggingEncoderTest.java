package com.esusu.backend.common.logging;

import static org.junit.jupiter.api.Assertions.*;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.logstash.logback.encoder.LogstashEncoder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

/**
 * Follow-up #4 encoder smoke — asserts that {@link LogstashEncoder} is
 * on the classpath, encodes to well-formed JSON, and that the shape we
 * ship matches what dashboards expect (custom fields, MDC promotion).
 *
 * <p><b>Scope.</b> This is not a full Logback config-parse test — that
 * would require booting Spring under {@code sandbox} to exercise the
 * {@code <springProfile>} block, which is what the integration ITs do
 * anyway. This test asserts the encoder-level guarantees so a version
 * bump of {@code logstash-logback-encoder} that changes serialization
 * shape gets caught by {@code mvn test} rather than at sandbox boot.
 *
 * <p>{@link PiiRedactingConverter} is exercised in its own test — this
 * one only proves the encoder path is wired.
 */
class JsonLoggingEncoderTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    @DisplayName("LogstashEncoder emits valid JSON with expected top-level fields")
    void encodesValidJson() throws Exception {
        LoggerContext ctx = new LoggerContext();
        LogstashEncoder encoder = new LogstashEncoder();
        encoder.setContext(ctx);
        encoder.setCustomFields("{\"application\":\"esusu-backend\",\"environment\":\"unit-test\"}");
        encoder.addIncludeMdcKeyName("correlationId");
        encoder.start();
        assertTrue(encoder.isStarted(), "LogstashEncoder should start clean with our config");

        MDC.put("correlationId", "test-corr-123");
        try {
            LoggingEvent event = new LoggingEvent();
            event.setLoggerContext(ctx);
            event.setLoggerName("com.esusu.backend.testevent");
            event.setLevel(Level.INFO);
            event.setMessage("hello structured logs");
            event.setTimeStamp(System.currentTimeMillis());
            event.setMDCPropertyMap(java.util.Map.of("correlationId", "test-corr-123"));

            byte[] rendered = encoder.encode(event);
            String line = new String(rendered, java.nio.charset.StandardCharsets.UTF_8).trim();

            JsonNode node = JSON.readTree(line);
            assertEquals("esusu-backend", node.get("application").asText(),
                    "customFields.application should surface at top level");
            assertEquals("unit-test", node.get("environment").asText(),
                    "customFields.environment should surface at top level");
            assertEquals("INFO", node.get("level").asText());
            assertEquals("hello structured logs", node.get("message").asText());
            assertEquals("test-corr-123", node.get("correlationId").asText(),
                    "MDC correlationId should be promoted to a top-level field, not nested");
            // Ensure `@timestamp` is present (LogstashEncoder's standard name).
            assertTrue(node.has("@timestamp"),
                    "LogstashEncoder should emit @timestamp — dashboards rely on it");
        } finally {
            MDC.remove("correlationId");
            encoder.stop();
        }
    }

    @Test
    @DisplayName("Each encoded line is a single JSON object (newline-delimited)")
    void oneLineOneObject() throws Exception {
        LoggerContext ctx = new LoggerContext();
        LogstashEncoder encoder = new LogstashEncoder();
        encoder.setContext(ctx);
        encoder.setCustomFields("{\"application\":\"esusu-backend\"}");
        encoder.start();
        try {
            LoggingEvent event = new LoggingEvent();
            event.setLoggerContext(ctx);
            event.setLoggerName("test");
            event.setLevel(Level.WARN);
            event.setMessage("multi-word event");
            event.setTimeStamp(System.currentTimeMillis());
            event.setMDCPropertyMap(java.util.Map.of());

            String line = new String(encoder.encode(event), java.nio.charset.StandardCharsets.UTF_8);
            long newlines = line.chars().filter(c -> c == '\n').count();
            assertEquals(1L, newlines,
                    "Every encoded event should end with exactly one newline (NDJSON), was: " + line);
            // Everything before the newline should be a parseable JSON object.
            String jsonPart = line.substring(0, line.length() - 1);
            JsonNode parsed = JSON.readTree(jsonPart);
            assertTrue(parsed.isObject(), "Encoded line must be a JSON object");
        } finally {
            encoder.stop();
        }
    }
}
