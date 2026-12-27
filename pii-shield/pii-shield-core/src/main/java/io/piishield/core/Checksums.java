package io.piishield.core;

/** Check-digit validation, used to keep ordinary long numbers from being masked by mistake. */
final class Checksums {

    private static final int[][] VERHOEFF_MULTIPLY = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9}, {1, 2, 3, 4, 0, 6, 7, 8, 9, 5},
            {2, 3, 4, 0, 1, 7, 8, 9, 5, 6}, {3, 4, 0, 1, 2, 8, 9, 5, 6, 7},
            {4, 0, 1, 2, 3, 9, 5, 6, 7, 8}, {5, 9, 8, 7, 6, 0, 4, 3, 2, 1},
            {6, 5, 9, 8, 7, 1, 0, 4, 3, 2}, {7, 6, 5, 9, 8, 2, 1, 0, 4, 3},
            {8, 7, 6, 5, 9, 3, 2, 1, 0, 4}, {9, 8, 7, 6, 5, 4, 3, 2, 1, 0}};

    private static final int[][] VERHOEFF_PERMUTE = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9}, {1, 5, 7, 6, 2, 8, 3, 0, 9, 4},
            {5, 8, 0, 3, 7, 9, 6, 1, 4, 2}, {8, 9, 1, 6, 0, 4, 3, 5, 2, 7},
            {9, 4, 5, 3, 1, 2, 6, 8, 7, 0}, {4, 2, 8, 6, 5, 7, 3, 9, 0, 1},
            {2, 7, 9, 3, 8, 0, 6, 4, 1, 5}, {7, 0, 4, 6, 9, 1, 3, 2, 5, 8}};

    private Checksums() {
    }

    /** Verhoeff check, used by Aadhaar. Non-digits are ignored. */
    static boolean verhoeff(CharSequence value) {
        int check = 0;
        int position = 0;
        for (int i = value.length() - 1; i >= 0; i--) {
            char c = value.charAt(i);
            if (c >= '0' && c <= '9') {
                check = VERHOEFF_MULTIPLY[check][VERHOEFF_PERMUTE[position++ % 8][c - '0']];
            }
        }
        return position > 0 && check == 0;
    }

    /** Luhn check, used by payment cards. Non-digits are ignored. */
    static boolean luhn(CharSequence value) {
        int sum = 0;
        int position = 0;
        for (int i = value.length() - 1; i >= 0; i--) {
            char c = value.charAt(i);
            if (c >= '0' && c <= '9') {
                int digit = c - '0';
                if (position++ % 2 == 1) {
                    digit = digit * 2 > 9 ? digit * 2 - 9 : digit * 2;
                }
                sum += digit;
            }
        }
        return position > 0 && sum % 10 == 0;
    }
}
