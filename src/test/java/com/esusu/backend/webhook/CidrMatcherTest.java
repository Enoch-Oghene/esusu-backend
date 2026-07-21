package com.esusu.backend.webhook;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link CidrMatcher} (Phase 12). No Spring context —
 * the matcher is a plain constructor + method.
 *
 * <p>Coverage focus:
 * <ul>
 *   <li>Correct membership decisions for IPv4 ranges at various prefix
 *       lengths (/8, /16, /24, /32, /0).</li>
 *   <li>IPv6 basic support — the class claims v6 symmetry.</li>
 *   <li>Malformed CIDR entries fail loudly at construction, not silently
 *       at match time.</li>
 *   <li>Null / empty / v6-vs-v4 mismatch matches return false, not throw.</li>
 * </ul>
 */
class CidrMatcherTest {

    @Test
    @DisplayName("empty list => matches nothing, isEmpty is true")
    void emptyList() {
        CidrMatcher m = new CidrMatcher(List.of());
        assertTrue(m.isEmpty());
        assertFalse(m.matches("35.190.1.2"));
        assertFalse(m.matches("::1"));
    }

    @Test
    @DisplayName("bare host is treated as /32")
    void bareHostImpliesSlash32() {
        CidrMatcher m = new CidrMatcher(List.of("35.190.1.2"));
        assertTrue(m.matches("35.190.1.2"));
        assertFalse(m.matches("35.190.1.3"));
    }

    @Test
    @DisplayName("/24 matches only within the last-octet range")
    void slash24() {
        CidrMatcher m = new CidrMatcher(List.of("192.168.1.0/24"));
        assertTrue(m.matches("192.168.1.0"));
        assertTrue(m.matches("192.168.1.128"));
        assertTrue(m.matches("192.168.1.255"));
        assertFalse(m.matches("192.168.2.0"));
        assertFalse(m.matches("192.168.0.255"));
    }

    @Test
    @DisplayName("/16 matches the wider network")
    void slash16() {
        CidrMatcher m = new CidrMatcher(List.of("10.0.0.0/16"));
        assertTrue(m.matches("10.0.0.1"));
        assertTrue(m.matches("10.0.255.255"));
        assertFalse(m.matches("10.1.0.0"));
    }

    @Test
    @DisplayName("/0 matches every IPv4 address")
    void slashZeroMatchesAllV4() {
        CidrMatcher m = new CidrMatcher(List.of("0.0.0.0/0"));
        assertTrue(m.matches("35.190.1.2"));
        assertTrue(m.matches("127.0.0.1"));
        assertTrue(m.matches("255.255.255.255"));
    }

    @Test
    @DisplayName("multiple CIDR entries — any match is enough")
    void multipleEntries() {
        CidrMatcher m = new CidrMatcher(List.of("35.190.0.0/16", "203.0.113.7"));
        assertTrue(m.matches("35.190.99.1"));
        assertTrue(m.matches("203.0.113.7"));
        assertFalse(m.matches("35.191.0.0"));
        assertFalse(m.matches("203.0.113.8"));
    }

    @Test
    @DisplayName("non-3-bit-boundary prefix — /20")
    void slash20() {
        // 10.10.0.0/20 => range 10.10.0.0 - 10.10.15.255
        CidrMatcher m = new CidrMatcher(List.of("10.10.0.0/20"));
        assertTrue(m.matches("10.10.0.0"));
        assertTrue(m.matches("10.10.15.255"));
        assertFalse(m.matches("10.10.16.0"));
        assertFalse(m.matches("10.10.16.1"));
    }

    @Test
    @DisplayName("null / blank / malformed IP inputs return false, do not throw")
    void malformedIpInputsReturnFalse() {
        CidrMatcher m = new CidrMatcher(List.of("35.190.0.0/16"));
        assertFalse(m.matches(null));
        assertFalse(m.matches(""));
        assertFalse(m.matches("   "));
        assertFalse(m.matches("not-an-ip"));
        assertFalse(m.matches("999.999.999.999"));
    }

    @Test
    @DisplayName("v4 range does NOT accidentally match a v6 address")
    void v4RangeVsV6Address() {
        CidrMatcher m = new CidrMatcher(List.of("10.0.0.0/8"));
        assertFalse(m.matches("::1"), "v6 loopback must not match v4 range");
        assertFalse(m.matches("fe80::1"));
    }

    @Test
    @DisplayName("v6 CIDR — /128 exact match")
    void v6Slash128() {
        CidrMatcher m = new CidrMatcher(List.of("2001:db8::1/128"));
        assertTrue(m.matches("2001:db8::1"));
        assertFalse(m.matches("2001:db8::2"));
    }

    @Test
    @DisplayName("v6 CIDR — /64 network prefix")
    void v6Slash64() {
        CidrMatcher m = new CidrMatcher(List.of("2001:db8::/64"));
        assertTrue(m.matches("2001:db8::1"));
        assertTrue(m.matches("2001:db8::ffff:ffff"));
        assertFalse(m.matches("2001:db9::1"));
    }

    @Test
    @DisplayName("malformed CIDR strings throw at construction, not at match time")
    void malformedCidrFailsAtConstruction() {
        assertThrows(IllegalArgumentException.class,
                () -> new CidrMatcher(List.of("35.190.0.0/33")),
                "prefix out of range");
        assertThrows(IllegalArgumentException.class,
                () -> new CidrMatcher(List.of("not-a-cidr/24")),
                "unresolvable host");
        assertThrows(IllegalArgumentException.class,
                () -> new CidrMatcher(List.of("10.0.0.0/abc")),
                "non-numeric prefix");
    }

    @Test
    @DisplayName("blank entries in the list are ignored, not treated as /0")
    void blankEntriesIgnored() {
        // Trailing whitespace / empty entries are common in env-var-supplied lists.
        CidrMatcher m = new CidrMatcher(List.of("", "  ", "35.190.0.0/16"));
        assertFalse(m.isEmpty());
        assertFalse(m.matches("1.2.3.4"), "blank entries must NOT act as catch-all");
        assertTrue(m.matches("35.190.99.1"));
    }
}
