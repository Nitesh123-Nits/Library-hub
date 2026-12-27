package io.piishield.core;

/** Kinds of personal or secret data, each with a fixed masking rule. */
public enum PiiType {

    PAN(ValueMasker.LAST_FOUR),
    AADHAAR(ValueMasker.LAST_FOUR),
    MOBILE(ValueMasker.LAST_FOUR),
    ACCOUNT_NUMBER(ValueMasker.LAST_FOUR),
    CARD_NUMBER(ValueMasker.LAST_FOUR),
    /** Passport, voter ID, driving licence and similar. Detected by key name only. */
    GOVERNMENT_ID(ValueMasker.LAST_FOUR),
    EMAIL(ValueMasker.LOCAL_PART),
    UPI_ID(ValueMasker.LOCAL_PART),
    NAME(ValueMasker.INITIALS),
    DATE_OF_BIRTH(ValueMasker.REDACT),
    ADDRESS(ValueMasker.REDACT),
    /** Passwords, OTPs, CVVs, tokens and keys. Nothing is ever revealed. */
    SECRET(ValueMasker.REDACT);

    private final ValueMasker masker;

    PiiType(ValueMasker masker) {
        this.masker = masker;
    }

    /** Masks a value already known to be of this type. Null stays null. */
    public String mask(String value) {
        return value == null || value.isBlank() ? value : masker.mask(value);
    }
}
