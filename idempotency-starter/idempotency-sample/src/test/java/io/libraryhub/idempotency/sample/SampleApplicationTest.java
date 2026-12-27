package io.libraryhub.idempotency.sample;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SampleApplicationTest {

    @Autowired
    TestRestTemplate http;

    @Test
    void aDoubleClickPaysOnce() {
        assertThat(pay("tap-1")).contains("PAY-1");
        assertThat(pay("tap-1")).contains("PAY-1");
        assertThat(pay("tap-2")).contains("PAY-2");
    }

    private String pay(String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Customer-Id", "C-1");
        headers.set("Idempotency-Key", key);
        return http.postForObject("/payments", new HttpEntity<>("{\"loanId\":\"L-1\",\"amount\":2500.50}", headers), String.class);
    }
}
