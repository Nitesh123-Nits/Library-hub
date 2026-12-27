package io.piishield.core;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Field names whose values are masked whatever they look like. This is the only way to catch data with
 * no recognisable shape, such as a bank account number, an OTP or a name.
 */
final class SensitiveKeys {

    private static final Map<PiiType, List<String>> DEFAULTS = Map.ofEntries(
            Map.entry(PiiType.PAN, List.of("pan", "panNumber", "panNo", "panCard")),
            Map.entry(PiiType.AADHAAR, List.of("aadhaar", "aadhaarNumber", "aadhaarNo", "aadhar", "aadharNumber", "aadharNo")),
            Map.entry(PiiType.MOBILE, List.of("mobile", "mobileNumber", "mobileNo", "phone", "phoneNumber", "phoneNo", "msisdn")),
            Map.entry(PiiType.ACCOUNT_NUMBER, List.of("accountNumber", "accountNo", "accNumber", "accNo", "acctNo", "bankAccount", "iban")),
            Map.entry(PiiType.CARD_NUMBER, List.of("cardNumber", "cardNo")),
            Map.entry(PiiType.GOVERNMENT_ID, List.of("passport", "passportNumber", "passportNo", "voterId", "drivingLicence",
                    "drivingLicense", "dlNumber", "ckycNumber")),
            Map.entry(PiiType.EMAIL, List.of("email", "emailId", "emailAddress")),
            Map.entry(PiiType.UPI_ID, List.of("vpa", "upiId", "upiAddress")),
            Map.entry(PiiType.NAME, List.of("customerName", "firstName", "middleName", "lastName", "fullName", "fatherName",
                    "motherName", "nomineeName", "accountHolderName", "beneficiaryName")),
            Map.entry(PiiType.DATE_OF_BIRTH, List.of("dob", "dateOfBirth", "birthDate")),
            Map.entry(PiiType.ADDRESS, List.of("addressLine", "addressLine1", "addressLine2", "residentialAddress",
                    "permanentAddress", "currentAddress")),
            Map.entry(PiiType.SECRET, List.of("password", "passwd", "pwd", "secret", "clientSecret", "apiKey", "authorization",
                    "accessToken", "refreshToken", "idToken", "authToken", "otp", "pin", "mpin", "cvv", "cvc")));

    private static final int MAX_KEY_LENGTH = 64;

    private final Map<String, PiiType> typeByKey = new HashMap<>();

    /**
     * @param additional extra keys per type; these win over defaults
     * @param ignored    keys never treated as sensitive
     */
    SensitiveKeys(Map<PiiType, Set<String>> additional, Set<String> ignored) {
        DEFAULTS.forEach(this::register);
        additional.forEach(this::register);
        ignored.forEach(key -> typeByKey.remove(normalise(key)));
    }

    private void register(PiiType type, Collection<String> keys) {
        for (String key : keys) {
            String normalised = normalise(key);
            if (normalised.isEmpty()) {
                throw new IllegalArgumentException("Sensitive key must contain letters or digits: '" + key + "'");
            }
            typeByKey.put(normalised, type);
        }
    }

    /**
     * Type of the field name that ends at {@code end}, or null. Every trailing part of a compound name counts:
     * beneficiaryAccountNumber and customer_mobile are sensitive, but "mapping" does not match "pin".
     */
    PiiType typeOfNameEndingAt(String text, int end) {
        int start = end;
        while (start > 0 && end - start < MAX_KEY_LENGTH && isNameChar(text.charAt(start - 1))) {
            start--;
        }
        start = skipEscape(text, start, end);
        for (int i = start; i < end; i++) {
            if (i == start || isPartStart(text, i)) {
                PiiType type = typeByKey.get(normalise(text.substring(i, end)));
                if (type != null) {
                    return type;
                }
            }
        }
        return null;
    }

    private static boolean isPartStart(String text, int i) {
        char previous = text.charAt(i - 1);
        return previous == '_' || previous == '-' || isUpper(text.charAt(i)) && !isUpper(previous);
    }

    /** In "\npan", "%26pan" and a unicode escape before "pan", the leading characters belong to the escape. */
    private static int skipEscape(String text, int start, int end) {
        if (start == 0) {
            return start;
        }
        char before = text.charAt(start - 1);
        int skip = 0;
        if (before == '%') {
            skip = 2;
        } else if (before == '\\' && start < end) {
            skip = text.charAt(start) == 'u' ? 5 : 1;
        }
        return Math.min(end, start + skip);
    }

    static boolean isNameChar(char c) {
        return c >= 'a' && c <= 'z' || isUpper(c) || c >= '0' && c <= '9' || c == '_' || c == '-';
    }

    private static boolean isUpper(char c) {
        return c >= 'A' && c <= 'Z';
    }

    /** accountNumber, account_number and ACCOUNT-NUMBER are the same key. */
    private static String normalise(String key) {
        StringBuilder out = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (isNameChar(c) && c != '_' && c != '-') {
                out.append(isUpper(c) ? (char) (c + 32) : c);
            }
        }
        return out.toString();
    }
}
