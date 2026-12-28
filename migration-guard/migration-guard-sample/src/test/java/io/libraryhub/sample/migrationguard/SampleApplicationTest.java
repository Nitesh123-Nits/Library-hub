package io.libraryhub.sample.migrationguard;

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
    void checksTheTextAndExplainsMistakes() {
        assertThat(check("ALTER TABLE loan DROP COLUMN a")).contains("\"rule\":\"drop-column\"", "\"line\":1");
        assertThat(check("SELECT 1")).isEqualTo("[]");
        assertThat(check("-- migration-guard: allow drop-column\nSELECT 1")).contains("give a reason");
        assertThat(http.getForObject("/index.html", String.class)).contains("Migration Guard playground");
    }

    private String check(String sql) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);
        return http.postForObject("/playground/check", new HttpEntity<>(sql, headers), String.class);
    }
}
