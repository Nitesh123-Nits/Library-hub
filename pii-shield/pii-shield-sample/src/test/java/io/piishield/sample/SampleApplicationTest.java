package io.piishield.sample;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class SampleApplicationTest {

    @LocalServerPort
    int port;
    @Autowired
    RestTemplateBuilder builder;

    @Test
    void neitherLogsNorResponsesLeak(CapturedOutput output) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String body = """
                {"customerName":"Asha Rao","pan":"ABCPE1234F","mobile":"9876543210","accountNumber":"12345678901","amount":50000}""";

        String response = builder.build().postForObject("http://localhost:" + port + "/loan-applications",
                new HttpEntity<>(body, headers), String.class);

        assertThat(response).contains("XXXXXX234F", "\"amount\":50000").doesNotContain("Asha", "ABCPE1234F", "9876543210", "12345678901");
        assertThat(output.getAll()).contains("Received").doesNotContain("Asha", "ABCPE1234F", "9876543210", "12345678901");
    }
}
