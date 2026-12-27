package io.piishield.spring;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.piishield.core.PiiType;
import io.piishield.core.Sensitive;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ResponseMaskingTest {

    private static final Customer CUSTOMER = new Customer("C-1", "ABCPE1234F", 9876543210L,
            List.of("12345678901", "10987654321"), null, new Contact("asha@example.com"));

    @LocalServerPort
    int port;
    @Autowired
    ObjectMapper sharedMapper;
    @Autowired
    RestTemplateBuilder builder;
    @Autowired
    Api api;

    @Test
    void masksAnnotatedFieldsInResponses() throws Exception {
        JsonNode json = sharedMapper.readTree(http().getForObject(url("/customer"), String.class));

        assertThat(json.get("id").asText()).isEqualTo("C-1");
        assertThat(json.get("pan").asText()).isEqualTo("XXXXXX234F");
        assertThat(json.get("mobile").asText()).isEqualTo("XXXXXX3210");
        assertThat(json.get("accounts").get(1).asText()).isEqualTo("XXXXXXX4321");
        assertThat(json.get("aadhaar").isNull()).isTrue();
        assertThat(json.get("email").asText()).isEqualTo("a***@example.com");
    }

    /** The most dangerous possible bug: a partner such as a credit bureau receiving a masked PAN. */
    @Test
    void outgoingRequestsKeepRealValues() throws Exception {
        http().postForObject(url("/partner"), CUSTOMER, String.class);

        assertThat(api.partnerReceived).contains("ABCPE1234F", "9876543210", "12345678901", "asha@example.com");
        assertThat(sharedMapper.writeValueAsString(CUSTOMER)).contains("ABCPE1234F");
    }

    @Test
    void masksProblemDetailText() {
        HttpClientErrorException error = catchThrowableOfType(
                () -> http().getForObject(url("/fail"), String.class), HttpClientErrorException.class);

        assertThat(error.getResponseBodyAsString()).contains("No loan for XXXXXX234F").doesNotContain("ABCPE1234F");
    }

    private RestTemplate http() {
        return builder.build();
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    record Contact(@Sensitive(PiiType.EMAIL) String email) {
    }

    record Customer(String id,
                    @Sensitive(PiiType.PAN) String pan,
                    @Sensitive(PiiType.MOBILE) Long mobile,
                    @Sensitive(PiiType.ACCOUNT_NUMBER) List<String> accounts,
                    @Sensitive(PiiType.AADHAAR) String aadhaar,
                    @JsonUnwrapped Contact contact) {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(Api.class)
    static class TestApp {
    }

    @RestController
    static class Api {
        volatile String partnerReceived;

        @GetMapping("/customer")
        Customer customer() {
            return CUSTOMER;
        }

        @PostMapping("/partner")
        void partner(@RequestBody String body) {
            partnerReceived = body;
        }

        @GetMapping("/fail")
        void fail() {
            throw new IllegalArgumentException("No loan for ABCPE1234F");
        }

        @ExceptionHandler
        ProblemDetail handle(IllegalArgumentException e) {
            return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
