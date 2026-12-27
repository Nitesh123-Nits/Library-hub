package io.piishield.core;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Finds one type of PII by its shape.
 *
 * @param validator extra check on the matched text, such as a check digit
 * @param hints     a match always contains one of these, so other text is skipped cheaply; empty means unknown
 */
public record PatternDetector(PiiType type, Pattern pattern, Predicate<String> validator, List<String> hints) {

    /**
     * Start of a token. A letter before the token normally means "part of a longer word", except when
     * that letter ends an escape: "\n98..." in JSON, "%2B91..." in a URL, or a JSON unicode escape.
     */
    static final String START = "(?:(?<![A-Za-z0-9])|(?<=\\\\[nrtbf])|(?<=%[0-9A-Fa-f]{2})|(?<=\\\\u[0-9A-Fa-f]{4}))";
    private static final String END = "(?![A-Za-z0-9])";

    /** Known UPI handles only: a generic "x@y" rule would also match Java's Object.toString(). */
    private static final String UPI_HANDLES = "okhdfcbank|okicici|oksbi|okaxis|ybl|ibl|axl|paytm|upi|apl|yapl|rapl"
            + "|abfspay|waicici|wahdfcbank|waaxis|wasbi|ptsbi|ptyes|pthdfc|ptaxis|axisb|icici|sbi|hdfcbank|kotak"
            + "|freecharge|jupiteraxis|fam|slc|superyes";

    public PatternDetector {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(validator, "validator");
        hints = List.copyOf(hints);
    }

    public PatternDetector(PiiType type, String regex) {
        this(type, Pattern.compile(regex), match -> true, List.of());
    }

    private PatternDetector(PiiType type, String regex, String... hints) {
        this(type, Pattern.compile(regex), match -> true, List.of(hints));
    }

    boolean canMatch(String text) {
        if (hints.isEmpty()) {
            return true;
        }
        for (String hint : hints) {
            if (text.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    /** Order matters: longer or stricter shapes run before shorter ones. The leading lookaheads are only for speed. */
    static List<PatternDetector> defaults() {
        return List.of(
                // JWT, wherever it appears
                new PatternDetector(PiiType.SECRET, START + "eyJ[A-Za-z0-9_-]{5,}+\\.[A-Za-z0-9_-]{5,}+(?:\\.[A-Za-z0-9_-]*+)?", "eyJ"),
                new PatternDetector(PiiType.EMAIL,
                        START + "[A-Za-z0-9._+-]{1,64}+(?:@|%40)[A-Za-z0-9-]{1,63}+(?:\\.[A-Za-z0-9-]{2,63}+){1,4}", "@", "%40"),
                new PatternDetector(PiiType.UPI_ID,
                        START + "[A-Za-z0-9._-]{2,64}+(?:@|%40)(?i:" + UPI_HANDLES + ")" + END, "@", "%40"),
                new PatternDetector(PiiType.CARD_NUMBER,
                        Pattern.compile("(?=[2-68])" + START + "(?:[2-6]|8[12])(?:[ -]?[0-9]){12,17}" + END),
                        match -> digits(match) >= 14 && Checksums.luhn(match), List.of()),
                new PatternDetector(PiiType.AADHAAR,
                        Pattern.compile("(?=[2-9][0-9]{3})" + START + "[2-9][0-9]{3}([ -]?)[0-9]{4}\\1[0-9]{4}" + END), Checksums::verhoeff, List.of()),
                new PatternDetector(PiiType.MOBILE,
                        "(?=[+0-9])" + START + "(?:\\+?91[ -]?|0)?[6-9][0-9]{4}[ -]?[0-9]{5}" + END),
                // The 4th letter is the holder type
                new PatternDetector(PiiType.PAN,
                        "(?=[A-Za-z]{5}[0-9])" + START + "(?i:[A-Z]{3}[ABCFGHJLPT][A-Z][0-9]{4}[A-Z])" + END));
    }

    private static long digits(String text) {
        return text.chars().filter(c -> c >= '0' && c <= '9').count();
    }
}
