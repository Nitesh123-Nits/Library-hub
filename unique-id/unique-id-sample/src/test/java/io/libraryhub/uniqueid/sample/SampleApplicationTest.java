package io.libraryhub.uniqueid.sample;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SampleApplicationTest {

    @LocalServerPort
    int port;
    @Autowired
    RestTemplateBuilder builder;

    private RestTemplate http;

    @BeforeEach
    void setUp() {
        http = builder.rootUri("http://localhost:" + port).build();
    }

    @Test
    void usesTheConfiguredGenerators() {
        assertThat(http.postForObject("/loans", null, String.class))
                .containsPattern("\"loanId\":\"LN[0-9A-Z]{16}\"").containsPattern("\"bankReference\":\"[0-9]{12}\"");
    }

    @Test
    void thePlaygroundGeneratesOrExplains() {
        assertThat(generate(24)).contains("\"length\":24");
        assertThatThrownBy(() -> generate(12)).isInstanceOf(HttpClientErrorException.BadRequest.class).hasMessageContaining("at least 24");
        assertThat(http.getForObject("/index.html", String.class)).contains("Unique ID playground");
    }

    private String generate(int maxLength) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String body = """
                {"strategy":"RANDOM","prefix":"","characters":"0123456789","minLength":4,"maxLength":%d,"expectedIds":1000000000,"checkedByDatabase":false}""".formatted(maxLength);
        return http.postForObject("/playground/ids", new HttpEntity<>(body, headers), String.class);
    }
}
