package io.piishield.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masks PII inside free text: plain log lines, toString() output, JSON (also JSON escaped inside JSON),
 * XML and query strings. Immutable and thread-safe; create once and share.
 *
 * <p>Two passes: values next to a known field name first, then values recognisable by shape.
 * Valid JSON input stays valid JSON.
 */
public final class PiiMasker {

    private static final Pattern AUTH_SCHEME = Pattern.compile("(?i)(?:Bearer|Basic|Digest|ApiKey)[ ]{1,4}");
    private static final Pattern JSON_KEY_BEFORE = Pattern.compile("(\\\\{0,8}\")[ \\t]{0,8}:[ \\t]{0,8}$");
    private static final Pattern UUID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Set<String> NOT_VALUES = Set.of("null", "true", "false", "none", "undefined");
    private static final int JSON_LOOKBEHIND = 32;
    private static final int MAX_XML_TAG_LENGTH = 512;

    private final SensitiveKeys keys;
    private final List<PatternDetector> detectors;

    private PiiMasker(Builder builder) {
        this.keys = new SensitiveKeys(builder.additionalKeys, builder.ignoredKeys);
        List<PatternDetector> all = new ArrayList<>(builder.customDetectors);
        PatternDetector.defaults().stream().filter(d -> !builder.disabled.contains(d.type())).forEach(all::add);
        this.detectors = List.copyOf(all);
    }

    public static PiiMasker withDefaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Returns the same instance when nothing needed masking. */
    public String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = maskByKey(text);
        for (PatternDetector detector : detectors) {
            if (!detector.canMatch(result)) {
                continue;
            }
            result = maskByPattern(result, detector);
        }
        return result;
    }

    // ---- pass 1: key names ------------------------------------------------------------------------

    private String maskByKey(String text) {
        StringBuilder out = null;
        int copied = 0;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            Value value = null;
            if (c == ':' || c == '=') {
                value = valueAfterSeparator(text, i);
            } else if (c == '>') {
                value = valueAfterXmlTag(text, i);
            }
            i++;
            if (value == null) {
                continue;
            }
            i = Math.max(i, value.end);
            String raw = text.substring(value.start, value.end);
            if (raw.isBlank() || NOT_VALUES.contains(raw.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (out == null) {
                out = new StringBuilder(text.length() + 16);
            }
            out.append(text, copied, value.start).append(value.quote).append(value.type.mask(raw)).append(value.quote);
            copied = value.end;
        }
        return out == null ? text : out.append(text, copied, text.length()).toString();
    }

    /** @param quote quote to add around the mask, when bare JSON is replaced by text */
    private record Value(int start, int end, String quote, PiiType type) {
    }

    private Value valueAfterSeparator(String text, int separator) {
        int keyEnd = separator;
        while (keyEnd > 0 && isBlank(text.charAt(keyEnd - 1))) {
            keyEnd--;
        }
        int quoteEnd = keyEnd;
        if (keyEnd > 0 && isQuote(text.charAt(keyEnd - 1))) {
            keyEnd--;
            while (keyEnd > 0 && text.charAt(keyEnd - 1) == '\\') {
                keyEnd--;
            }
        }
        PiiType type = keys.typeOfNameEndingAt(text, keyEnd);
        if (type == null) {
            return null;
        }
        String keyQuote = text.substring(keyEnd, quoteEnd);

        int start = separator + 1;
        while (start < text.length() && (isBlank(text.charAt(start)) || text.charAt(start) == '=' || text.charAt(start) == '>')) {
            start++; // also covers "==" and "=>"
        }
        int afterEscapes = start;
        while (afterEscapes < text.length() && text.charAt(afterEscapes) == '\\') {
            afterEscapes++;
        }
        if (afterEscapes < text.length() && isQuote(text.charAt(afterEscapes))) {
            int valueStart = afterEscapes + 1;
            return new Value(valueStart, closingQuote(text, valueStart, text.substring(start, valueStart)), "", type);
        }
        if (text.startsWith("{", start) || text.startsWith("[{", start) || text.startsWith(ValueMasker.REDACTED, start)) {
            return null; // nested object: its own fields are examined separately; or already masked
        }
        if (text.startsWith("[", start)) { // a list, e.g. {Authorization=[Bearer abc]}: redact its whole content
            int close = text.indexOf(']', start);
            return new Value(start + 1, close < 0 ? text.length() : close, keyQuote, PiiType.SECRET);
        }
        int scanFrom = start;
        if (type == PiiType.SECRET) {
            Matcher scheme = AUTH_SCHEME.matcher(text).region(start, text.length());
            scanFrom = scheme.lookingAt() ? scheme.end() : start;
        }
        int end = bareValueEnd(text, scanFrom, type == PiiType.NAME || type == PiiType.ADDRESS);
        return new Value(start, end, keyQuote, type);
    }

    /** {@code <accountNumber>123</accountNumber>}, with or without a namespace prefix or attributes. */
    private Value valueAfterXmlTag(String text, int tagEnd) {
        int open = tagEnd - 1;
        int limit = Math.max(0, tagEnd - MAX_XML_TAG_LENGTH);
        while (open >= limit && text.charAt(open) != '<' && text.charAt(open) != '>') {
            open--;
        }
        if (open < limit || text.charAt(open) != '<') {
            return null;
        }
        int nameEnd = open + 1;
        while (nameEnd < tagEnd && (SensitiveKeys.isNameChar(text.charAt(nameEnd)) || text.charAt(nameEnd) == ':')) {
            nameEnd++;
        }
        PiiType type = keys.typeOfNameEndingAt(text, nameEnd);
        if (type == null) {
            return null;
        }
        int end = text.indexOf('<', tagEnd);
        return new Value(tagEnd + 1, end < 0 ? text.length() : end, "", type);
    }

    private static boolean isBlank(char c) {
        return c == ' ' || c == '\t';
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'';
    }

    /** Finds the matching quote; one with more backslashes before it is part of the value. */
    private static int closingQuote(String text, int from, String quote) {
        char quoteChar = quote.charAt(quote.length() - 1);
        int escapes = quote.length() - 1;
        for (int i = text.indexOf(quoteChar, from); i >= 0; i = text.indexOf(quoteChar, i + 1)) {
            int backslashes = 0;
            while (i - backslashes > from && text.charAt(i - backslashes - 1) == '\\') {
                backslashes++;
            }
            if (backslashes <= escapes || (escapes == 0 && backslashes % 2 == 0)) {
                return i - backslashes + (escapes == 0 ? backslashes : 0);
            }
        }
        return text.length(); // truncated text: treat the rest as the value rather than leak it
    }

    private static int bareValueEnd(String text, int from, boolean allowSpaces) {
        int i = from;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (",;&)}]<>\"'\\\r\n".indexOf(c) >= 0 || (!allowSpaces && Character.isWhitespace(c))) {
                break;
            }
            i++;
        }
        return i;
    }

    // ---- pass 2: shapes ---------------------------------------------------------------------------

    private static String maskByPattern(String text, PatternDetector detector) {
        Matcher matcher = detector.pattern().matcher(text);
        StringBuilder out = null;
        JsonCursor cursor = null;
        int copied = 0;
        while (matcher.find()) {
            String match = matcher.group();
            if (match.isEmpty() || !detector.validator().test(match) || insideUuid(text, matcher.start(), matcher.end())) {
                continue;
            }
            if (out == null) {
                out = new StringBuilder(text.length() + 16);
                cursor = new JsonCursor(text);
            }
            String quote = quoteForBareJsonNumber(text, matcher.start(), matcher.end(), cursor);
            out.append(text, copied, matcher.start()).append(quote).append(detector.type().mask(match)).append(quote);
            copied = matcher.end();
        }
        return out == null ? text : out.append(text, copied, text.length()).toString();
    }

    private static boolean insideUuid(String text, int start, int end) {
        int from = Math.max(0, start - 36);
        Matcher uuid = UUID.matcher(text).region(from, Math.min(text.length(), end + 36));
        while (uuid.find()) {
            if (uuid.start() <= start && uuid.end() >= end) {
                return true;
            }
        }
        return false;
    }

    /** {@code {"ref":9876543210}} must become {@code {"ref":"XXXXXX3210"}}, or log pipelines drop the line. */
    private static String quoteForBareJsonNumber(String text, int start, int end, JsonCursor cursor) {
        if (!Character.isDigit(text.charAt(start)) || !endsJsonValue(text, end)) {
            return "";
        }
        Matcher before = JSON_KEY_BEFORE.matcher(text).region(Math.max(0, start - JSON_LOOKBEHIND), start);
        if (before.find()) {
            return before.group(1);
        }
        return cursor.isOutsideString(start) ? "\"" : "";
    }

    private static boolean endsJsonValue(String text, int end) {
        while (end < text.length() && Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        return end < text.length() && ",}]".indexOf(text.charAt(end)) >= 0;
    }

    /** Walks a JSON document once, telling whether a position is inside a string. */
    private static final class JsonCursor {
        private final String text;
        private final boolean json;
        private int position;
        private boolean inString;

        JsonCursor(String text) {
            this.text = text;
            this.json = text.startsWith("{") || text.startsWith("[{") || text.startsWith("[\"");
        }

        boolean isOutsideString(int target) {
            if (!json) {
                return false;
            }
            for (; position < target; position++) {
                char c = text.charAt(position);
                if (c == '\\' && inString) {
                    position++;
                } else if (c == '"') {
                    inString = !inString;
                }
            }
            return !inString;
        }
    }

    /** Configures a {@link PiiMasker}. */
    public static final class Builder {
        private final Map<PiiType, Set<String>> additionalKeys = new EnumMap<>(PiiType.class);
        private final Set<String> ignoredKeys = new HashSet<>();
        private final Set<PiiType> disabled = EnumSet.noneOf(PiiType.class);
        private final List<PatternDetector> customDetectors = new ArrayList<>();

        private Builder() {
        }

        /** Masks the values of these field names as the given type. */
        public Builder keys(PiiType type, Iterable<String> names) {
            Set<String> target = additionalKeys.computeIfAbsent(type, t -> new HashSet<>());
            names.forEach(name -> target.add(Objects.requireNonNull(name, "key name")));
            return this;
        }

        /** Stops treating these field names as sensitive. Shape detection still applies to their values. */
        public Builder ignoreKeys(Iterable<String> names) {
            names.forEach(ignoredKeys::add);
            return this;
        }

        /** Turns off built-in shape detection for a type. Its field names still apply. */
        public Builder disablePattern(PiiType type) {
            disabled.add(type);
            return this;
        }

        /** Adds a shape. It runs on every log line, so avoid patterns that backtrack heavily. */
        public Builder detector(PatternDetector detector) {
            customDetectors.add(Objects.requireNonNull(detector, "detector"));
            return this;
        }

        public PiiMasker build() {
            return new PiiMasker(this);
        }
    }
}
