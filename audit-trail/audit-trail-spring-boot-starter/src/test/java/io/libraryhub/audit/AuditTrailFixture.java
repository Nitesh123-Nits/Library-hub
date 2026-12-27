package io.libraryhub.audit;

import java.util.Base64;
import java.util.Map;

final class AuditTrailFixture {

    static final String SECRET_1 = Base64.getEncoder().encodeToString("test-only-secret-number-one-32-bytes".getBytes());
    static final String SECRET_2 = Base64.getEncoder().encodeToString("test-only-secret-number-two-32-bytes".getBytes());

    private AuditTrailFixture() {
    }

    static ChainSigner signer() {
        return new ChainSigner(Map.of("k1", SECRET_1), "k1");
    }
}
