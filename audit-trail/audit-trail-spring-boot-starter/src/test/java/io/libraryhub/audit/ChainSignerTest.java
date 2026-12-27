package io.libraryhub.audit;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChainSignerTest {

    @Test
    void refusesWeakMissingOrBrokenKeysWithoutPrintingThem() {
        assertThatThrownBy(() -> new ChainSigner(Map.of(), "k1")).hasMessageContaining("active-key");
        assertThatThrownBy(() -> new ChainSigner(Map.of("k1", "c2hvcnQ="), "k1")).hasMessageContaining("at least 32 bytes");
        assertThatThrownBy(() -> new ChainSigner(Map.of("k1", "not base64!"), "k1"))
                .hasMessageContaining("not valid Base64").hasMessageNotContaining("not base64!").hasNoCause();
    }
}
