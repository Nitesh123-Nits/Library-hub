package io.libraryhub.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChangeDetectorTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final ChangeDetector detector = new ChangeDetector(JSON, AuditTrailFixture.signer()::fingerprint);

    record Customer(String name, BigDecimal limit, @AuditMasked String pan, List<String> tags) {
    }

    @Test
    void keepsOnlyWhatChanged() {
        String changes = text(new Customer("Asha", new BigDecimal("1000.00"), "ABCPE1234F", List.of("a")),
                new Customer("Asha", new BigDecimal("2000.50"), "ABCPE1234F", List.of("a", "b")));
        assertThat(changes).isEqualTo("""
                {"limit":{"from":1000.00,"to":2000.50},"tags":{"from":["a"],"to":["a","b"]}}""");
    }

    @Test
    void equalAmountsWithDifferentScaleAreNoChange() throws Exception {
        assertThat(changes(Map.of("a", new BigDecimal("1000"), "b", 10), Map.of("a", new BigDecimal("1000.00"), "b", new BigDecimal("10.0"))).size()).isZero();
        assertThat(changes(Map.of("a", 1), Map.of("a", "1")).size()).isEqualTo(1);
    }

    @Test
    void aMaskedFieldShowsThatItChangedButNotItsValue() throws Exception {
        JsonNode changes = changes(new Customer("Asha", null, "ABCPE1234F", null), new Customer("Asha", null, "ABCPE9999F", null));
        assertThat(changes.size()).isEqualTo(1);
        assertThat(changes.at("/pan/from").asText()).startsWith("masked:").isNotEqualTo(changes.at("/pan/to").asText());
        assertThat(changes.toString()).doesNotContain("ABCPE");
    }

    @Test
    void creationAndDeletionListEveryField() throws Exception {
        assertThat(changes(null, Map.of("a", 1)).toString()).isEqualTo("{\"a\":{\"from\":null,\"to\":1}}");
        assertThat(changes(Map.of("a", 1), null).toString()).isEqualTo("{\"a\":{\"from\":1,\"to\":null}}");
        assertThat(detector.changes(null, null)).isNull();
    }

    @Test
    void aSnapshotMustHaveFields() {
        assertThatThrownBy(() -> detector.freeze("text")).isInstanceOf(IllegalArgumentException.class);
    }

    private JsonNode changes(Object before, Object after) throws Exception {
        return JSON.readTree(text(before, after));
    }

    private String text(Object before, Object after) {
        return detector.changes(detector.freeze(before), detector.freeze(after));
    }
}
