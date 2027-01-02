package io.libraryhub.observability;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DataCleanerTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "http://kyc/check?pan=ABCPE1234F&x=1                  | http://kyc/check",
            "https://kyc:8443/a/b#token=1                         | https://kyc:8443/a/b",
            "http://kyc?pan=1                                     | http://kyc",
            "http://user:secret@kyc/check                         | http://kyc/check",
            "I/O error on GET request for \"http://k/a?b=1\": null | I/O error on GET request for \"http://k/a\": null",
            "select * from loan where id = ?                      | select * from loan where id = ?",
            "/orders/{id}                                         | /orders/{id}"})
    void dropsQueryStringsAndPasswordsOfAddresses(String value, String expected) {
        assertThat(new DataCleaner(List.of()).clean(value)).isEqualTo(expected);
    }

    @Test
    void dropsTheQueryOfAPath() {
        DataCleaner cleaner = new DataCleaner(List.of());
        assertThat(cleaner.cleanPath("/kyc?pan=ABCPE1234F")).isEqualTo("/kyc");
        assertThat(cleaner.cleanPath("/orders/{id}")).isEqualTo("/orders/{id}");
    }

    @Test
    void aFailingMaskerLosesTheValueInsteadOfLeakingIt() {
        DataCleaner cleaner = new DataCleaner(List.of(value -> {
            throw new IllegalStateException("broken");
        }));
        assertThat(cleaner.clean("ABCPE1234F")).isEqualTo("[removed: masking failed]");
        assertThat(cleaner.clean((String) null)).isNull();
    }
}
