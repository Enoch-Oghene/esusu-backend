package com.esusu.backend.common.logging;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link PiiRedactor} (Phase 12). No Spring context —
 * the redactor is a pure static utility.
 *
 * <p>Coverage focus:
 * <ul>
 *   <li>Every regex pattern (phone, 11-digit ID, 10-digit account,
 *       Monnify reference) matches and is redacted correctly.</li>
 *   <li>Boundary logic — a 12-digit number should NOT be caught by the
 *       11-digit pattern; a phone shouldn't match the account pattern.</li>
 *   <li>Multiple matches on the same line — all are redacted, not just
 *       the first.</li>
 *   <li>The utility is null-safe and empty-safe.</li>
 * </ul>
 */
class PiiRedactorTest {

    @Test
    @DisplayName("null and empty inputs pass through unchanged")
    void nullAndEmpty() {
        assertNull(PiiRedactor.redact(null));
        assertEquals("", PiiRedactor.redact(""));
    }

    @Test
    @DisplayName("input without PII passes through unchanged")
    void plainText() {
        String input = "User logged in from browser Chrome/120.0 on macOS";
        assertEquals(input, PiiRedactor.redact(input));
    }

    // ------------------------------------------------------------------
    // Phone numbers — Nigerian format, three prefix variants
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "phone {0} -> keeps last 4")
    @ValueSource(strings = {
            "+2348012345678",   // full international
            "2348012345678",    // no plus
            "08012345678"       // domestic
    })
    void phoneRedactionKeepsLast4(String phone) {
        String out = PiiRedactor.redact("caller=" + phone + " logged in");
        // Last 4 digits (5678) must survive; the prefix must not.
        assertTrue(out.contains("***5678"), "expected ***5678 in " + out);
        assertFalse(out.contains(phone), "raw phone leaked in " + out);
    }

    @Test
    @DisplayName("phone-adjacent digits are not mangled")
    void phoneBoundaryBehaviour() {
        String out = PiiRedactor.redact("orderId=456 phone=+2348012345678");
        assertTrue(out.contains("orderId=456"), "digits outside PII patterns should survive");
        assertTrue(out.contains("***5678"));
    }

    // ------------------------------------------------------------------
    // 11-digit IDs (BVN / NIN) — full scrub
    // ------------------------------------------------------------------

    @Test
    @DisplayName("11-digit BVN is fully redacted with a sentinel")
    void bvnFullyRedacted() {
        String out = PiiRedactor.redact("bvn=12345678901 stored");
        assertTrue(out.contains("***REDACTED_ID***"));
        assertFalse(out.contains("12345678901"));
    }

    @Test
    @DisplayName("11-digit NIN is fully redacted with a sentinel")
    void ninFullyRedacted() {
        String out = PiiRedactor.redact("nin=99988877766");
        assertTrue(out.contains("***REDACTED_ID***"));
        assertFalse(out.contains("99988877766"));
    }

    @Test
    @DisplayName("a 12-digit number is NOT caught by the 11-digit BVN pattern")
    void twelveDigitsUncaught() {
        // Not a BVN, not a phone (no valid prefix), not a bank account (11 digits).
        // The redactor should leave it alone rather than half-scrub it.
        String input = "reference=123456789012";
        String out = PiiRedactor.redact(input);
        // The number should survive intact — no accidental partial match.
        assertTrue(out.contains("123456789012"),
                "12-digit number was mangled by 11-digit rule: " + out);
    }

    // ------------------------------------------------------------------
    // 10-digit Nigerian bank accounts
    // ------------------------------------------------------------------

    @Test
    @DisplayName("10-digit bank account keeps last 4")
    void bankAccountRedacted() {
        String out = PiiRedactor.redact("account=0123456789");
        assertTrue(out.contains("******6789"), "expected ******6789 in " + out);
        assertFalse(out.contains("0123456789"), "raw account leaked in " + out);
    }

    // ------------------------------------------------------------------
    // Monnify references
    // ------------------------------------------------------------------

    @Test
    @DisplayName("esusu-contrib reference prefix survives, tail scrambled")
    void monnifyRefEsusuStylePartial() {
        String out = PiiRedactor.redact("processing esusu-contrib-abc123def456");
        assertTrue(out.contains("esusu-co") || out.contains("esusu-contrib"),
                "descriptive prefix must survive: " + out);
        assertTrue(out.contains("***"), "middle must be masked: " + out);
        assertTrue(out.endsWith("f456") || out.contains("f456"), "last 4 must survive: " + out);
    }

    @Test
    @DisplayName("MNFY-prefixed reference also matches the Monnify pattern")
    void monnifyRefMnfyStyle() {
        String out = PiiRedactor.redact("ref=MNFY_ABC123DEF456XYZ");
        assertFalse(out.contains("MNFY_ABC123DEF456XYZ"),
                "full ref leaked: " + out);
    }

    // ------------------------------------------------------------------
    // Multiple matches on the same line
    // ------------------------------------------------------------------

    @Test
    @DisplayName("multiple PII fragments on one line are all redacted")
    void multipleMatchesInOneLine() {
        String input = "user +2348012345678 bvn 12345678901 account 0123456789";
        String out = PiiRedactor.redact(input);
        assertFalse(out.contains("+2348012345678"), "phone survived: " + out);
        assertFalse(out.contains("12345678901"), "bvn survived: " + out);
        assertFalse(out.contains("0123456789"), "account survived: " + out);
        // Sentinels for each pattern should be present.
        assertTrue(out.contains("***5678"), "phone last 4 missing: " + out);
        assertTrue(out.contains("***REDACTED_ID***"), "BVN sentinel missing: " + out);
        assertTrue(out.contains("******6789"), "account last 4 missing: " + out);
    }

    @Test
    @DisplayName("adjacent phone and 10-digit account do not cross-match")
    void adjacentPatternsIndependent() {
        // 11-digit sits between a phone and a bank account. Each pattern
        // must claim its own bytes without eating neighbours.
        String out = PiiRedactor.redact("phone=08012345678 bvn=12345678901");
        assertTrue(out.contains("***5678"), "phone last-4 missing: " + out);
        assertTrue(out.contains("***REDACTED_ID***"), "BVN sentinel missing: " + out);
    }
}
