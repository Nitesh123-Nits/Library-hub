package io.piishield.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** All numbers here are made up; the Aadhaar and card values only satisfy the check digit. */
class PiiMaskerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final PiiMasker masker = PiiMasker.withDefaults();

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            // by shape
            "PAN ABCPE1234F ok                  | PAN XXXXXX234F ok",
            "pan is abcpe1234f                  | pan is XXXXXX234f",
            "Aadhaar 2341 2341 2346 seen        | Aadhaar XXXX XXXX 2346 seen",
            "id 234123412346                    | id XXXXXXXX2346",
            "call 9876543210 now                | call XXXXXX3210 now",
            "call +91 98765 43210               | call +XX XXXXX X3210",
            "card 4111 1111 1111 1111           | card XXXX XXXX XXXX 1111",
            "mail asha.rao@example.co.in sent   | mail a***@example.co.in sent",
            "paid 9876543210@ybl                | paid 9***@ybl",
            "t=eyJhbGciOi.eyJzdWIiOi.c2lnbmF0   | t=[REDACTED]",
            // by key name
            "accountNumber=12345678901          | accountNumber=XXXXXXX8901",
            "beneficiaryAccountNumber: 123456789| beneficiaryAccountNumber: XXXXXXX89",
            "ACCOUNT_NUMBER=12345678901         | ACCOUNT_NUMBER=XXXXXXX8901",
            "User(otp=482913, id=7)             | User(otp=[REDACTED], id=7)",
            "customerName=Asha Rao, city=Pune   | customerName=A*** R***, city=Pune",
            "Authorization: Bearer abc.def x=1  | Authorization: [REDACTED] x=1",
            "{Authorization=[Basic dXNlcjpw]}   | {Authorization=[[REDACTED]]}",
            "?mobile=919876543210&x=1           | ?mobile=XXXXXXXX3210&x=1",
            "to=%2B919876543210                 | to=%2BXXXXXXXX3210",
            "<ns:accountNumber t=`a`>123456789012</ns:accountNumber> | <ns:accountNumber t=`a`>XXXXXXXX9012</ns:accountNumber>",
            "accountNo => 12345678901           | accountNo => XXXXXXX8901",
            "a=1%26accountNo=12345678901        | a=1%26accountNo=XXXXXXX8901",
            "passportNumber=K1234567            | passportNumber=XXXXXX67",
    })
    void masks(String input, String expected) {
        assertThat(masker.mask(input)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2026-12-26T22:15:03.123+05:30 INFO 12345 --- [nio-8080-exec-1] c.a.LoanService : done",
            "epochMillis 1798303503123, epochSeconds 1798303503, nanos 1798303503123456789",
            "traceId=4bf92f3577b34da6a3ce929d0e0e4736 spanId=00f067aa0ba902b7",
            "request 550e8400-e29b-41d4-a716-234123412346",
            "loan 234123412345 has a wrong Aadhaar check digit",
            "java.lang.Object@1a2b3c shipping mapping spinning",
            "{\"email\":null,\"otp\":true}",
            "amount=250000.50 emi=4350 tenure=60",
            "Basic information about the pan card process",
            ""})
    void leavesOrdinaryTextUntouched(String input) {
        assertThat(masker.mask(input)).isSameAs(input);
    }

    @Test
    void nullStaysNull() {
        assertThat(masker.mask(null)).isNull();
    }

    @Test
    void jsonStaysValidEvenForBareNumbers() throws Exception {
        String input = """
                {"accountNumber":12345678901,"ref":9876543210,"list":[9876543210, 5],"otp":["1","2"],"amount":10.5,
                 "note":"a,9876543210,b","mobile":9876543210}""";
        Map<?, ?> out = JSON.readValue(masker.mask(input), Map.class);
        assertThat(out.get("accountNumber")).isEqualTo("XXXXXXX8901");
        assertThat(out.get("ref")).isEqualTo("XXXXXX3210");
        assertThat(out.get("list")).isEqualTo(List.of("XXXXXX3210", 5));
        assertThat(out.get("otp")).isEqualTo(List.of("[REDACTED]"));
        assertThat(out.get("amount")).isEqualTo(10.5);
        assertThat(out.get("note")).isEqualTo("a,XXXXXX3210,b");
    }

    @Test
    void masksJsonEscapedInsideJson() throws Exception {
        String partner = JSON.writeValueAsString(Map.of("accountNumber", 12345678901L, "customerName", "Asha \"AR\" Rao",
                "ref", 9876543210L, "city", "Pune"));
        String once = JSON.writeValueAsString(Map.of("message", partner));
        String twice = JSON.writeValueAsString(Map.of("message", once));

        String maskedPartner = (String) JSON.readValue(masker.mask(once), Map.class).get("message");
        String maskedOnce = (String) JSON.readValue(masker.mask(twice), Map.class).get("message");
        for (String text : List.of(maskedPartner, (String) JSON.readValue(maskedOnce, Map.class).get("message"))) {
            assertThat(JSON.readValue(text, Map.class).get("city")).isEqualTo("Pune");
            assertThat(text).doesNotContain("Asha", "Rao", "12345678901", "9876543210");
        }
    }

    @Test
    void escapedNewlineBeforeAValueDoesNotHideIt() throws Exception {
        String line = JSON.writeValueAsString(Map.of("message", "failed\n9876543210\npan=ABCPE1234F\tABCPE1234F\naccountNo=12345678901"));
        assertThat(masker.mask(line)).doesNotContain("9876543210", "ABCPE1234F", "12345678901");
    }

    @Test
    void truncatedJsonIsMaskedToTheEnd() {
        assertThat(masker.mask("{\"password\":\"hunter2 and mo")).isEqualTo("{\"password\":\"[REDACTED]");
    }

    @Test
    void maskingTwiceChangesNothing() {
        String once = masker.mask("pan=ABCPE1234F mobile=9876543210 otp=123456 mail a.b@example.com accountNumber=12345678901");
        assertThat(masker.mask(once)).isEqualTo(once);
    }

    @Test
    void customKeysPatternsAndSwitches() {
        PiiMasker custom = PiiMasker.builder()
                .keys(PiiType.ACCOUNT_NUMBER, List.of("loanRef"))
                .ignoreKeys(List.of("pin"))
                .disablePattern(PiiType.MOBILE)
                .detector(new PatternDetector(PiiType.SECRET, "CUST-[0-9]{6}"))
                .build();
        assertThat(custom.mask("loan_ref=12345678901 pin=400001 ref 9876543210 CUST-123456"))
                .isEqualTo("loan_ref=XXXXXXX8901 pin=400001 ref 9876543210 [REDACTED]");
    }

    @Test
    void hugeHostileInputDoesNotOverflowOrStall() {
        for (String unit : List.of("a", "9", "\\", "\"", "eyJ", "a@", "a.", "<", "pan=", "otp\":\"", "9876543210,", "4-", "{\"mobile\":")) {
            String text = "{" + unit.repeat(200_000 / unit.length());
            long start = System.nanoTime();
            masker.mask(text);
            assertThat((System.nanoTime() - start) / 1_000_000).as("ms for repeated '%s'", unit).isLessThan(3_000);
        }
    }
}
