package io.libraryhub.sample.observability;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {"server.port=18080", "demo.payment-url=http://localhost:18080"})
@AutoConfigureObservability
class SampleApplicationTest {

    @Autowired
    TestRestTemplate http;

    @ParameterizedTest
    @CsvSource({"ok, 200, sent in the background", "slow, 200, sent in the background", "fail, 502, The bank refused the connection"})
    void everyButtonShowsItsLogLines(String payment, int status, String expected) throws InterruptedException {
        ResponseEntity<String> response = http.postForEntity("/orders?payment=" + payment, null, String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(status);

        String traceId = response.getHeaders().getFirst("X-Trace-Id");
        String logs = "";
        for (Instant end = Instant.now().plus(Duration.ofSeconds(5)); !logs.contains(expected) && Instant.now().isBefore(end); ) {
            Thread.sleep(50);
            logs = http.getForObject("/demo/logs/" + traceId, String.class);
        }
        assertThat(logs).contains("Order received", "Payment for order", expected);
    }
}
