package com.esusu.backend.webhook;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;

/**
 * Small CIDR matcher used by {@link MonnifyIpAllowlistFilter}. Parses
 * strings like {@code "35.190.0.0/16"} or a bare {@code "35.190.1.2"}
 * (treated as {@code /32}), and answers whether a given remote IP falls
 * inside any of the configured entries.
 *
 * <p>Handled at boot: each CIDR is parsed once into {@link CidrRange} so
 * the hot path is a byte comparison, not a re-parse.
 *
 * <p>IPv6 supported symmetrically (Monnify itself is currently IPv4-only
 * but there's no reason to bake that in).
 */
public final class CidrMatcher {

    private final List<CidrRange> ranges;

    public CidrMatcher(List<String> cidrs) {
        this.ranges = cidrs.stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(CidrRange::parse)
                .toList();
    }

    public boolean isEmpty() {
        return ranges.isEmpty();
    }

    /** True if {@code ip} falls inside any configured CIDR range. */
    public boolean matches(String ip) {
        if (ip == null || ip.isBlank()) return false;
        byte[] addr;
        try {
            addr = InetAddress.getByName(ip).getAddress();
        } catch (UnknownHostException e) {
            return false;
        }
        for (CidrRange r : ranges) {
            if (r.contains(addr)) return true;
        }
        return false;
    }

    /** Immutable parsed CIDR entry. Compares octet-by-octet with a mask. */
    static final class CidrRange {
        private final byte[] base;
        private final int prefixBits;

        private CidrRange(byte[] base, int prefixBits) {
            this.base = base;
            this.prefixBits = prefixBits;
        }

        static CidrRange parse(String cidr) {
            int slash = cidr.indexOf('/');
            String hostPart = slash < 0 ? cidr : cidr.substring(0, slash);
            int prefixBits;
            try {
                byte[] base = InetAddress.getByName(hostPart).getAddress();
                int defaultBits = base.length * 8; // 32 for IPv4, 128 for IPv6
                prefixBits = slash < 0 ? defaultBits : Integer.parseInt(cidr.substring(slash + 1));
                if (prefixBits < 0 || prefixBits > defaultBits) {
                    throw new IllegalArgumentException("CIDR prefix out of range: " + cidr);
                }
                return new CidrRange(base, prefixBits);
            } catch (UnknownHostException | NumberFormatException e) {
                throw new IllegalArgumentException("Invalid CIDR entry: " + cidr, e);
            }
        }

        boolean contains(byte[] addr) {
            if (addr.length != base.length) return false; // v4 vs v6 mismatch
            int fullBytes = prefixBits / 8;
            int remainderBits = prefixBits % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (addr[i] != base[i]) return false;
            }
            if (remainderBits == 0) return true;
            int mask = 0xFF << (8 - remainderBits);
            return (addr[fullBytes] & mask) == (base[fullBytes] & mask);
        }

        @Override
        public String toString() {
            byte[] b = base;
            return Arrays.toString(b) + "/" + prefixBits;
        }
    }
}
