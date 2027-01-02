package io.piishield.core;

/** Stands in for PII Shield's class of this name, which is not a dependency of this library. */
public final class PiiMasker {

    public String mask(String text) {
        return text.replaceAll("[A-Z]{5}[0-9]{4}[A-Z]", "******");
    }
}
