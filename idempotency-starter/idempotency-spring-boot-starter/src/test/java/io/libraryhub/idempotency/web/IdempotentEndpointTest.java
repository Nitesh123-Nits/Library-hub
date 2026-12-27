package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.CallerResolver;
import io.libraryhub.idempotency.Idempotent;
import io.libraryhub.idempotency.UnfinishedPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IdempotentEndpointTest {

    private static final String BODY = "{\"amount\":1000}";

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM idempotency_record");
        Api.runs.set(0);
        Api.failing = true;
    }

    @Test
    void aRepeatGetsTheSameResponseWithoutRunningAgain() throws Exception {
        HttpResponse<String> first = post("/orders", "k1", BODY);
        HttpResponse<String> second = post("/orders", "k1", "{ \"amount\" : 1000.00 }");

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(second.body()).isEqualTo(first.body()).contains("order-1");
        assertThat(second.headers().firstValue("Location")).contains("/orders/1");
        assertThat(second.headers().firstValue("Content-Type")).isEqualTo(first.headers().firstValue("Content-Type"));
        assertThat(first.headers().firstValue("Idempotency-Replayed")).isEmpty();
        assertThat(second.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(Api.runs.get()).isEqualTo(1);
    }

    @Test
    void sameKeyWithAnotherBodyIsRefused() throws Exception {
        post("/orders", "k1", BODY);
        assertProblem(post("/orders", "k1", "{\"amount\":1000.01}"), 422, "IDEMPOTENCY_KEY_REUSED");
        assertThat(Api.runs.get()).isEqualTo(1);
    }

    @Test
    void keysDifferByCaseCallerAndOperation() throws Exception {
        post("/orders", "key", BODY);
        post("/orders", "KEY", BODY);
        post("/orders", "key", BODY, "customer-2");
        post("/rerun", "key", BODY);
        assertThat(Api.runs.get()).isEqualTo(4);
    }

    @Test
    void missingOrInvalidKeyIsRefused() throws Exception {
        assertProblem(post("/orders", null, BODY), 400, "IDEMPOTENCY_KEY_MISSING");
        assertProblem(post("/orders", "a b", BODY), 400, "IDEMPOTENCY_KEY_INVALID");
        assertProblem(post("/orders", "k".repeat(129), BODY), 400, "IDEMPOTENCY_KEY_INVALID");
        assertThat(Api.runs.get()).isZero();
    }

    @Test
    void anUnknownCallerIsNeverServed() throws Exception {
        assertThat(post("/orders", "k1", BODY, "").statusCode()).isEqualTo(500);
        assertThat(Api.runs.get()).isZero();
    }

    @Test
    void anInvalidRequestDoesNotUseUpTheKey() throws Exception {
        assertThat(post("/orders", "k1", "{\"amount\":").statusCode()).isEqualTo(400);
        assertThat(post("/orders", "k1", BODY).statusCode()).isEqualTo(201);
    }

    @Test
    void oneOfManySimultaneousRequestsRuns() throws Exception {
        Api.started = new CountDownLatch(1);
        Api.finish = new CountDownLatch(1);
        List<CompletableFuture<HttpResponse<String>>> calls = new ArrayList<>();
        calls.add(client.sendAsync(request("/slow", "k1", BODY, "customer-1"), HttpResponse.BodyHandlers.ofString()));
        assertThat(Api.started.await(10, TimeUnit.SECONDS)).isTrue();

        for (int i = 0; i < 10; i++) {
            HttpResponse<String> repeat = post("/slow", "k1", BODY);
            assertProblem(repeat, 409, "IDEMPOTENCY_IN_PROGRESS");
            assertThat(repeat.headers().firstValue("Retry-After")).isPresent();
        }
        Api.finish.countDown();

        assertThat(calls.get(0).get().statusCode()).isEqualTo(200);
        assertThat(post("/slow", "k1", BODY).body()).isEqualTo(calls.get(0).get().body());
        assertThat(Api.runs.get()).isEqualTo(1);
    }

    @Test
    void aBusinessRejectionIsReplayed() throws Exception {
        assertThat(post("/fail/business", "k1", BODY).statusCode()).isEqualTo(422);
        HttpResponse<String> second = post("/fail/business", "k1", BODY);
        assertThat(second.statusCode()).isEqualTo(422);
        assertThat(second.body()).isEqualTo("insufficient balance");
        assertThat(Api.runs.get()).isEqualTo(1);
    }

    @Test
    void aRejectionRenderedByTheErrorPageIsReplayed() throws Exception {
        assertThat(post("/fail/status", "k1", BODY).statusCode()).isEqualTo(404);
        HttpResponse<String> second = post("/fail/status", "k1", BODY);
        assertThat(second.statusCode()).isEqualTo(404);
        assertThat(second.body()).contains("404");
        assertThat(Api.runs.get()).isEqualTo(1);
    }

    /** The provider call may have timed out after money moved. */
    @Test
    void afterAnUnexpectedErrorTheHandlerNeverRunsAgain() throws Exception {
        assertThat(post("/fail/unexpected", "k1", BODY).statusCode()).isEqualTo(500);
        Api.failing = false;
        assertProblem(post("/fail/unexpected", "k1", BODY), 409, "IDEMPOTENCY_OUTCOME_UNKNOWN");
        assertThat(Api.runs.get()).isEqualTo(1);
    }

    @Test
    void afterACrashTheOutcomeIsUnknown() throws Exception {
        post("/orders", "k1", BODY);
        jdbc.update("UPDATE idempotency_record SET status = 'IN_PROGRESS', locked_until_ms = 0"); // what a killed process leaves
        assertProblem(post("/orders", "k1", BODY), 409, "IDEMPOTENCY_OUTCOME_UNKNOWN");
        assertThat(Api.runs.get()).isEqualTo(1);
    }

    @Test
    void rerunPolicyTriesAgain() throws Exception {
        assertThat(post("/rerun", "k1", BODY).statusCode()).isEqualTo(500);
        Api.failing = false;
        assertThat(post("/rerun", "k1", BODY).statusCode()).isEqualTo(200);
        jdbc.update("UPDATE idempotency_record SET status = 'IN_PROGRESS', locked_until_ms = 0");
        assertThat(post("/rerun", "k1", BODY).statusCode()).isEqualTo(200);
        assertThat(Api.runs.get()).isEqualTo(3);
    }

    @Test
    void aReleasingExceptionFreesTheKey() throws Exception {
        assertThat(post("/fail/release", "k1", BODY).statusCode()).isEqualTo(503);
        Api.failing = false;
        assertThat(post("/fail/release", "k1", BODY).statusCode()).isEqualTo(200);
        assertThat(Api.runs.get()).isEqualTo(2);
    }

    @Test
    void theClientGetsItsAnswerEvenIfTheOutcomeCannotBeRecorded() throws Exception {
        try {
            assertThat(post("/drops-table", "k1", BODY).statusCode()).isEqualTo(200);
        } finally {
            jdbc.execute("ALTER TABLE gone RENAME TO idempotency_record");
        }
        jdbc.update("UPDATE idempotency_record SET locked_until_ms = 0");
        assertProblem(post("/drops-table", "k1", BODY), 409, "IDEMPOTENCY_OUTCOME_UNKNOWN");
    }

    @Test
    void otherEndpointsAreUntouched() throws Exception {
        assertThat(post("/plain", "k1", BODY).body()).isEqualTo("1");
        assertThat(post("/plain", "k1", BODY).body()).isEqualTo("2");
    }

    private static void assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.body()).contains("\"code\":\"" + code + "\"");
    }

    private HttpResponse<String> post(String path, String key, String body) throws Exception {
        return post(path, key, body, "customer-1");
    }

    private HttpResponse<String> post(String path, String key, String body, String caller) throws Exception {
        return client.send(request(path, key, body, caller), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String path, String key, String body, String caller) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").header("X-Caller", caller)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return request.build();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(Api.class)
    static class TestApp {

        @Bean
        DataSource dataSource() {
            DataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:web;DB_CLOSE_DELAY=-1");
            new ResourceDatabasePopulator(new ClassPathResource("idempotency/schema-mysql.sql")).execute(dataSource);
            return dataSource;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean
        CallerResolver callerResolver() {
            return request -> request.getHeader("X-Caller");
        }
    }

    record Order(BigDecimal amount) {
    }

    static class InsufficientBalance extends RuntimeException {
    }

    static class NothingSent extends RuntimeException {
    }

    @RestController
    static class Api {
        static final AtomicInteger runs = new AtomicInteger();
        static volatile boolean failing;
        static volatile CountDownLatch started;
        static volatile CountDownLatch finish;

        private final JdbcTemplate jdbc;

        Api(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Idempotent
        @PostMapping("/orders")
        ResponseEntity<Map<String, Object>> create(@RequestBody Order order) {
            int run = runs.incrementAndGet();
            return ResponseEntity.created(URI.create("/orders/" + run)).body(Map.of("id", "order-" + run));
        }

        @Idempotent
        @PostMapping("/slow")
        String slow() throws InterruptedException {
            started.countDown();
            finish.await(10, TimeUnit.SECONDS);
            return "run " + runs.incrementAndGet();
        }

        @Idempotent(releaseOn = NothingSent.class)
        @PostMapping("/fail/{how}")
        String fail(@PathVariable String how) {
            runs.incrementAndGet();
            if (failing) {
                switch (how) {
                    case "business" -> throw new InsufficientBalance();
                    case "status" -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                    case "release" -> throw new NothingSent();
                    default -> throw new IllegalStateException("provider timed out");
                }
            }
            return "ok";
        }

        @Idempotent(onUnfinished = UnfinishedPolicy.RERUN)
        @PostMapping("/rerun")
        String rerun() {
            if (runs.incrementAndGet() > 0 && failing) {
                throw new IllegalStateException();
            }
            return "ok";
        }

        @Idempotent
        @PostMapping("/drops-table")
        String dropsTable() {
            jdbc.execute("ALTER TABLE idempotency_record RENAME TO gone");
            return "ok";
        }

        @PostMapping("/plain")
        String plain() {
            return String.valueOf(runs.incrementAndGet());
        }

        @ExceptionHandler
        ResponseEntity<String> handle(InsufficientBalance e) {
            return ResponseEntity.unprocessableEntity().body("insufficient balance");
        }

        @ExceptionHandler
        ResponseEntity<String> handle(NothingSent e) {
            return ResponseEntity.status(503).body("provider unavailable");
        }

        /** A catch-all like most services have; it must not swallow replays. */
        @ExceptionHandler
        ResponseEntity<String> handle(Exception e) throws Exception {
            if (e instanceof ResponseStatusException || e instanceof HttpMessageNotReadableException) {
                throw e; // left to Spring, which answers through the /error page
            }
            return ResponseEntity.internalServerError().body("error");
        }
    }
}
