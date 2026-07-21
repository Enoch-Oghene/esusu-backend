package com.esusu.backend.common.logging;

import java.util.regex.Pattern;

public final class PiiRedactor {

    private PiiRedactor() {}

    // Phone: covers +2348012345678, 2348012345678, 08012345678.
    // Uses lookbehind/ahead for boundaries so we don't cut mid-number.
    private static final Pattern PHONE = Pattern.compile(
            "(?<![0-9])(?:\\+?234|0)([0-9]{6,7})([0-9]{4})(?![0-9])");

    // 11-digit run (BVN / NIN). Runs before bank-account so it takes
    // precedence when a value could match either.
    private static final Pattern ELEVEN_DIGIT = Pattern.compile(
            "(?<![0-9])[0-9]{11}(?![0-9])");

    // 10-digit bank account.
    private static final Pattern TEN_DIGIT = Pattern.compile(
            "(?<![0-9])([0-9]{6})([0-9]{4})(?![0-9])");

    // Monnify-style refs (esusu-contrib-..., MNFY_..., etc.). Length >= 12.
    private static final Pattern MONNIFY_REF = Pattern.compile(
            "\\b((?:esusu-[a-z]+-|MNFY[_-]?|MFY[_-]?)[A-Za-z0-9-]{6,})\\b");

    /** Returns a redacted copy of the input, or the input unchanged if null / empty. */
    public static String redact(String input) {
        if (input == null || input.isEmpty()) return input;

        String out = input;

        // Monnify refs first — keep the descriptive prefix but scramble the tail.
        out = MONNIFY_REF.matcher(out).replaceAll(mr -> {
            String s = mr.group(1);
            if (s.length() <= 8) return java.util.regex.Matcher.quoteReplacement(s);
            String prefix = s.substring(0, Math.min(s.length() - 4, 8));
            String tail = s.substring(s.length() - 4);
            return java.util.regex.Matcher.quoteReplacement(prefix + "***" + tail);
        });

        // Phones: keep the last 4.
        out = PHONE.matcher(out).replaceAll("***$2");

        // 11-digit BVN/NIN: full scrub.
        out = ELEVEN_DIGIT.matcher(out).replaceAll("***REDACTED_ID***");

        // 10-digit bank accounts: keep last 4.
        out = TEN_DIGIT.matcher(out).replaceAll("******$2");

        return out;
    }
}
