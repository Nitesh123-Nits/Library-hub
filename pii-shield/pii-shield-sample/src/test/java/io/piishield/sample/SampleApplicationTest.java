package io.piishield.sample;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SampleApplicationTest {

    private static final String[] REAL_VALUES = {"Asha", "ABCPE1234F", "9876543210", "12345678901"};

    @LocalServerPort
    int port;
    @Autowired
    RestTemplateBuilder builder;

    private RestTemplate http;

    @BeforeEach
    void setUp() {
        http = builder.rootUri("http://localhost:" + port).build();
        http.delete("/playground/logs");
    }

    @Test
    void logsAndResponseAreMaskedButThePartnerGetsRealValues() {
        String response = apply(50000);

        assertThat(response).contains("XXXXXX234F", "\"amount\":50000").doesNotContain(REAL_VALUES);
        assertThat(get("/playground/logs")).contains("Received", "pan=XXXXXX234F").doesNotContain(REAL_VALUES);
        assertThat(get("/partner/credit-bureau")).contains(REAL_VALUES);
    }

    @Test
    void errorsAreMaskedToo() {
        HttpClientErrorException error = catchThrowableOfType(() -> apply(0), HttpClientErrorException.class);

        assertThat(error.getResponseBodyAsString()).contains("Invalid amount for PAN XXXXXX234F");
        assertThat(get("/playground/logs")).contains("IllegalArgumentException").doesNotContain(REAL_VALUES);
    }

    @Test
    void masksAnyText() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8));
        assertThat(http.postForObject("/playground/mask", new HttpEntity<>("beneAcc=123456789012 CUST-123456", headers), String.class))
                .isEqualTo("beneAcc=XXXXXXXX9012 [REDACTED]");
        assertThat(get("/playground/status")).contains("\"shieldOn\":true");
        assertThat(get("/index.html")).contains("PII Shield playground");
    }

    private String apply(long amount) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String body = """
                {"customerName":"Asha Rao","pan":"ABCPE1234F","mobile":"9876543210","accountNumber":"12345678901","amount":%d}""".formatted(amount);
        return http.postForObject("/loan-applications", new HttpEntity<>(body, headers), String.class);
    }

    private String get(String path) {
        return http.getForObject(path, String.class);
    }
}
