package io.libraryhub.audit;

final class Checks {

    private Checks() {
    }

    static void text(String name, String value, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        optionalText(name, value, maxLength);
    }

    static void optionalText(String name, String value, int maxLength) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(name + " is longer than " + maxLength + " characters");
        }
    }
}
