package io.libraryhub.audit.sample;

import com.fasterxml.jackson.databind.JsonNode;
import io.libraryhub.audit.AuditVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Also proves the starter works with JPA, where changes are written only at commit. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SampleApplicationTest {

    @Autowired
    TestRestTemplate http;
    @Autowired
    LoanRepository loans;
    @Autowired
    AuditVerifier verifier;

    @Test
    void auditsAJpaChangeAndRefusesAnAnonymousOne() {
        assertThat(changeLimit("75000", "ops-7").is2xxSuccessful()).isTrue();
        assertThat(changeLimit("99999", null).is5xxServerError()).isTrue();

        assertThat(loans.findById("L-1").orElseThrow().creditLimit()).isEqualByComparingTo(new BigDecimal("75000"));
        JsonNode history = http.getForObject("/loans/L-1/history", JsonNode.class);
        assertThat(history.size()).isEqualTo(1);
        assertThat(history.at("/0/actor/id").asText()).isEqualTo("ops-7");
        assertThat(history.at("/0/changes").asText()).contains("creditLimit").contains("75000").doesNotContain("mobile");
        assertThat(verifier.verify("LOAN", "L-1")).isEmpty();
    }

    private HttpStatusCode changeLimit(String limit, String opsUser) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (opsUser != null) {
            headers.set("X-Ops-User", opsUser);
        }
        String body = "{\"limit\":" + limit + ",\"reason\":\"salary revised\"}";
        return http.exchange("/loans/L-1/limit", HttpMethod.PUT, new HttpEntity<>(body, headers), String.class).getStatusCode();
    }
}
