package se.kommunfix.ai;

import java.util.regex.Pattern;

/**
 * Removes Swedish licence plate numbers from text: the old format ABC 123 and the newer ABC 12A,
 * with or without a space or hyphen, in any case. Swedish plates never use I, Q, V, Å, Ä or Ö.
 */
public final class LicensePlateRedactor {

    public static final String REPLACEMENT = "[registreringsnummer]";

    private static final Pattern PLATE =
            Pattern.compile(
                    "(?<![\\p{L}\\p{N}])[A-HJ-PR-UW-Z]{3}[ -]?\\d{2}[A-HJ-PR-UW-Z\\d](?![\\p{L}\\p{N}])",
                    Pattern.CASE_INSENSITIVE);

    private LicensePlateRedactor() {}

    public static String redact(String text) {
        return text == null ? "" : PLATE.matcher(text).replaceAll(REPLACEMENT);
    }
}
