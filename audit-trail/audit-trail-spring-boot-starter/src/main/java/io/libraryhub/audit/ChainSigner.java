package io.libraryhub.audit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

/**
 * Signs each row together with the hash of the row before it. Without the secret, which is not in the database,
 * nobody can change a row and make the chain fit again.
 */
final class ChainSigner {

    static final String FIRST_PREVIOUS_HASH = "0".repeat(64);
    private static final String ALGORITHM = "HmacSHA256";
    private static final int MIN_KEY_BYTES = 32;

    private final Map<String, SecretKeySpec> keys = new HashMap<>();
    private final String activeKeyId;

    ChainSigner(Map<String, String> base64Keys, String activeKeyId) {
        base64Keys.forEach((id, secret) -> {
            Checks.text("audit-trail key id", id, 32);
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(secret);
            } catch (IllegalArgumentException e) { // the cause would quote part of the secret
                throw new IllegalStateException("audit-trail.keys." + id + " is not valid Base64");
            }
            if (bytes.length < MIN_KEY_BYTES) {
                throw new IllegalStateException("audit-trail.keys." + id + " must be at least " + MIN_KEY_BYTES + " bytes");
            }
            keys.put(id, new SecretKeySpec(bytes, ALGORITHM));
        });
        if (activeKeyId == null || !keys.containsKey(activeKeyId)) {
            throw new IllegalStateException("audit-trail.active-key must name one of audit-trail.keys");
        }
        this.activeKeyId = activeKeyId;
    }

    String activeKeyId() {
        return activeKeyId;
    }

    boolean knows(String keyId) {
        return keys.containsKey(keyId);
    }

    /** The row's own hash field is ignored. */
    String sign(AuditRecord row) {
        return hmac(row.keyId(), row.previousHash(), Long.toString(row.sequence()), Long.toString(row.occurredAt().toEpochMilli()),
                row.actor().type().name(), row.actor().id(), row.action(), row.entityType(), row.entityId(),
                row.reason(), row.correlationId(), row.changes(), row.keyId());
    }

    boolean matches(AuditRecord row) {
        return MessageDigest.isEqual(sign(row).getBytes(StandardCharsets.US_ASCII), row.hash().getBytes(StandardCharsets.US_ASCII));
    }

    /** Shows that a hidden value changed, without letting anyone guess the value by hashing candidates. */
    String fingerprint(String value) {
        return "masked:" + hmac(activeKeyId, "fingerprint", value).substring(0, 16);
    }

    private String hmac(String keyId, String... fields) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(keys.get(keyId));
            for (String field : fields) { // length first, so that fields cannot run into each other; -1 marks null
                byte[] bytes = field == null ? new byte[0] : field.getBytes(StandardCharsets.UTF_8);
                mac.update(ByteBuffer.allocate(Integer.BYTES).putInt(field == null ? -1 : bytes.length).array());
                mac.update(bytes);
            }
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
