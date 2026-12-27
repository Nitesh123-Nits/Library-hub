package io.libraryhub.idempotency.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class HashingTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "{\"a\":1000,\"b\":[1,{\"x\":null}]} | { \"b\" : [1.0, {\"x\":null}], \"a\" : 1000.00 }",
            "{\"a\":0} | {\"a\":0.00}"})
    void sameMeaningSameBytes(String first, String second) {
        assertThat(json(first)).isEqualTo(json(second));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "{\"amount\":1000} | {\"amount\":1000.01}",
            "{\"amount\":1000} | {\"amount\":\"1000\"}",
            "{\"a\":[1,2]} | {\"a\":[2,1]}",
            "{\"a\":\"x,b:1\"} | {\"a\":\"x\",\"b\":1}",
            "{\"a\":9007199254740993} | {\"a\":9007199254740992}",
            "{\"a\":0.10000000000000000001} | {\"a\":0.1}"})
    void differentMeaningDifferentBytes(String first, String second) {
        assertThat(json(first)).isNotEqualTo(json(second));
    }

    @Test
    void hugeExponentStaysSmall() {
        assertThat(json("{\"a\":1e999999}").length()).isLessThan(50);
    }

    @Test
    void brokenJsonIsHashedAsItIs() {
        assertThat(json("{\"a\":")).isEqualTo("{\"a\":");
    }

    @Test
    void partsCannotRunIntoEachOther() {
        assertThat(Hashing.sha256(Hashing.bytes("ab"), Hashing.bytes("c")))
                .isNotEqualTo(Hashing.sha256(Hashing.bytes("a"), Hashing.bytes("bc")));
    }

    private static String json(String body) {
        return new String(Hashing.canonicalBody(Hashing.bytes(body), "application/json;charset=UTF-8"));
    }
}
