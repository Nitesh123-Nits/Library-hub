package io.piishield.core;

/**
 * Masks one known value. Implementations never return the input when they do not understand it.
 * Output contains only characters that are safe inside JSON strings.
 */
@FunctionalInterface
interface ValueMasker {

    String REDACTED = "[REDACTED]";

    String mask(String value);

    ValueMasker REDACT = value -> REDACTED;

    /**
     * Keeps separators and at most the last four letters/digits. Short values reveal fewer,
     * so that an 8-character ID is not half exposed.
     */
    ValueMasker LAST_FOUR = value -> {
        int significant = (int) value.chars().filter(Character::isLetterOrDigit).count();
        int toHide = significant - (significant >= 10 ? 4 : significant >= 6 ? 2 : 0);
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                out.append(c);
            } else if (toHide > 0) {
                out.append('X');
                toHide--;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    };

    /** {@code nitesh@example.com -> n***@example.com}. The fixed star count hides the length. */
    ValueMasker LOCAL_PART = value -> {
        int at = value.indexOf('@');
        int separator = 1;
        if (at < 0) {
            at = value.indexOf("%40");
            separator = 3;
        }
        if (at < 1 || at + separator >= value.length()) {
            return REDACTED;
        }
        return value.charAt(0) + "***" + value.substring(at);
    };

    /** {@code Asha Rao -> A*** R***}. */
    ValueMasker INITIALS = value -> {
        StringBuilder out = new StringBuilder();
        for (String word : value.trim().split("\\s+")) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            if (Character.isLetter(word.charAt(0))) {
                out.append(word.charAt(0));
            }
            out.append("***");
        }
        return out.toString();
    };
}
