# Observability Starter: the full guide

How to add the library to your services, solve incidents with it, and close the gaps it cannot close by itself.
In a hurry? The [README](README.md) has the short version. The Java and Logback examples here are also tests
([GuideTest](observability-spring-boot-starter/src/test/java/io/libraryhub/observability/GuideTest.java)), so they work as written.

1. [How it works](#1-how-it-works)
2. [Add it to a service](#2-add-it-to-a-service)
3. [Check that it works](#3-check-that-it-works)
4. [Set up your logs](#4-set-up-your-logs)
5. [Solve an incident](#5-solve-an-incident)
6. [Turn on traces](#6-turn-on-traces)
7. [Turn on metrics](#7-turn-on-metrics)
8. [Known limits, and how to close them](#8-known-limits-and-how-to-close-them)
9. [Add your own steps](#9-add-your-own-steps)
10. [Keep customer data out](#10-keep-customer-data-out)
11. [All settings](#11-all-settings)
12. [Tests](#12-tests)
13. [Roll it out to many services](#13-roll-it-out-to-many-services)
14. [Problems and solutions](#14-problems-and-solutions)

## 1. How it works

Every request gets a random **trace ID** when it reaches your first service. The library passes it on with each call, and
puts it on every log line.

```mermaid
flowchart LR
  U[Customer] -- request --> A[Order service]
  A -- "HTTP header<br/>traceparent" --> B[Payment service]
  A -- "Kafka header<br/>traceparent" --> C[Notification service]
  A -- "X-Trace-Id" --> U
  A & B & C -- "log lines with<br/>the same trace ID" --> L[Loki, in Grafana]
```

| Word | Meaning |
|---|---|
| **Trace** | Everything that happened because of one request, in all services |
| **Trace ID** | Its name: 32 characters, such as `4bf92f3577b34da6a3ce929d0e0e4736` |
| **Span** | One step of it, with a duration: an HTTP call, a query, a Kafka message |
| **Sampling** | Sending only a share of the traces, to save storage. Log lines always have their ID |

## 2. Add it to a service

**You need** Java 17 or later and Spring Boot 3.5.

**Maven:**

```xml
<dependency>
  <groupId>io.github.nitesh123-nits</groupId>
  <artifactId>observability-spring-boot-starter</artifactId>
  <version>0.2.0</version>
</dependency>
```

**Gradle:**

```groovy
implementation 'io.github.nitesh123-nits:observability-spring-boot-starter:0.2.0'
```

Your build must know where to find it: see [how to reach the package](../README.md#use-a-library). To try it before a
release, run `mvn clean install` in this folder and use `0.2.0-SNAPSHOT`.

**Give the service a name,** if it has none yet:

```yaml
spring:
  application:
    name: loan-service
```

That is all. Remove other tracing libraries if you have them, such as Spring Cloud Sleuth, a Zipkin reporter, or a filter of
your own that sets an ID.

## 3. Check that it works

Start the service and look for this line:

```
Observability: trace IDs in logs, traces not sent (set observability.collector to send them)
```

Then call any endpoint:

```bash
curl -i http://localhost:8080/your/endpoint
```

- The response has a header such as `X-Trace-Id: 4bf92f3577b34da6a3ce929d0e0e4736`.
- The log lines of that request contain the same ID.

**Lines that start with `Observability:` and have the level WARN** name something that would lose the ID, and how to fix it.
Fix those first.

## 4. Set up your logs

**Without a Logback file of your own,** there is nothing to do.

**With your own `logback-spring.xml`,** add `%X{traceId:-}` to the pattern:

```xml
<configuration>
  <include resource="org/springframework/boot/logging/logback/defaults.xml"/>

  <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
    <encoder>
      <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%X{traceId:-}] [%thread] %logger{36} - %msg%n</pattern>
    </encoder>
  </appender>

  <root level="INFO">
    <appender-ref ref="CONSOLE"/>
  </root>
</configuration>
```

**JSON logs are easier to search** by level, service or message. But check first whether something already reads your logs in
their present form.

- Without a Logback file of your own: set `observability.json-logs: true`.
- With one: replace the `<encoder>` with this.

  ```xml
  <encoder class="org.springframework.boot.logging.logback.StructuredLogEncoder">
    <format>ecs</format>
  </encoder>
  ```

**With Log4j2,** put `%X{traceId}` in your pattern. The startup check only knows Logback, so check one line yourself.

## 5. Solve an incident

### Find the trace ID

| You have | Do this |
|---|---|
| A customer's complaint | Ask for the ID on the error screen (see below) |
| An API client's report | Ask for the `X-Trace-Id` response header |
| An error in the logs | Copy the ID from that line |
| Only a time and a customer | Search for an order or loan number in the logs, and copy the ID from a line that has it |

### Search for it in Grafana

Open **Explore**, choose **Loki**, and run these. Replace `namespace` and `app` with labels that your logs have.

| Question | Query |
|---|---|
| What happened to this request, in all services? | `{namespace="prod"} \|= "4bf92f3577b34da6a3ce929d0e0e4736"` |
| Which errors were there? (text logs) | `{namespace="prod"} \|= "ERROR"` |
| Which errors were there? (JSON logs) | `{namespace="prod"} \| json \| log_level="ERROR"` |
| What did one service do for this request? | `{namespace="prod", app="loan-service"} \|= "4bf92f3577b34da6a3ce929d0e0e4736"` |

Sort by **oldest first**, and read it from top to bottom. The first error is usually the cause; later ones are consequences.

### Put the ID into error responses

Then a screenshot from a customer is enough to find the request:

```java
@RestControllerAdvice
class ApiErrors {

    @ExceptionHandler(IllegalStateException.class)
    ProblemDetail handle(IllegalStateException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, "The loan could not be checked");
        problem.setProperty("traceId", MDC.get("traceId"));
        return problem;
    }
}
```

Is your web frontend on another domain? A browser only lets it read the header if your CORS setup allows it:
`exposedHeaders("X-Trace-Id")`.

## 6. Turn on traces

Logs tell you what happened. Traces also show where the time went, and need two more programs next to your Grafana:

- an **OpenTelemetry Collector**, which receives traces from the services
- **Tempo**, which stores them for Grafana

The [demo](demo) has small working settings for both: [collector.yml](demo/collector.yml), [tempo.yml](demo/tempo.yml), and
the [Grafana data sources](demo/grafana/provisioning/datasources/datasources.yml) that link logs and traces. Production needs
lasting storage and access control on top, so involve your platform team.

Then point each service at the collector, in `application.yml`:

```yaml
observability:
  collector: http://otel-collector:4318
  sampling: 0.1
```

or with environment variables in Kubernetes:

```yaml
env:
  - name: OBSERVABILITY_COLLECTOR
    value: http://otel-collector.observability:4318
  - name: OBSERVABILITY_SAMPLING
    value: "0.1"
```

**Which share to send?** Use `1.0` in test environments. In production start with `0.1`, and raise it while your storage
allows. The first service decides for the whole request, so a trace is never half sent.

## 7. Turn on metrics

Let Prometheus read `/actuator/prometheus` of each service:

```yaml
scrape_configs:
  - job_name: services
    metrics_path: /actuator/prometheus
    static_configs:
      - targets: [loan-service:8080, payment-service:8080]
```

Does the service use Spring Security? Then allow this path for Prometheus, or it gets a 401.

Import [services.json](demo/grafana/dashboards/services.json) in Grafana under **Dashboards > New > Import** for a first
dashboard. It expects data sources with the IDs `prometheus` and `loki`.

Useful queries:

| Question | Query |
|---|---|
| Requests per second | `sum by (application, uri) (rate(http_server_requests_seconds_count[5m]))` |
| Share of failed requests | `sum by (application) (rate(http_server_requests_seconds_count{status=~"5.."}[5m])) / sum by (application) (rate(http_server_requests_seconds_count[5m]))` |
| Response time that 95% stay under | `histogram_quantile(0.95, sum by (le, application, uri) (rate(http_server_requests_seconds_bucket[5m])))` |
| Requests waiting for a database connection | `hikaricp_connections_pending` |

Percentiles are estimates between fixed limits: 50, 100, 200 and 500 ms, and 1, 2, 5 and 10 s. To change the limits, set
`management.metrics.distribution.slo.http.server.requests`.

## 8. Known limits, and how to close them

The library works from outside your code, so it cannot reach everything. These are the gaps, and the code that closes them.

### `CompletableFuture.supplyAsync()` without an executor loses the ID

**Why:** the ID belongs to a thread. Without an executor, Java uses a pool that Spring does not manage.

```java
CompletableFuture.supplyAsync(() -> paymentClient.status(id));                  // ID lost
CompletableFuture.supplyAsync(() -> paymentClient.status(id), paymentExecutor); // ID kept
```

**Fix:** declare the executor as a bean, and always pass it. The same goes for `runAsync` and `thenApplyAsync`.

```java
@Bean
ThreadPoolTaskExecutor paymentExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(8);
    executor.setMaxPoolSize(8);
    executor.setQueueCapacity(100);
    executor.setThreadNamePrefix("payment-");
    return executor;
}
```

This is better without tracing too. Java's shared pool is sized for calculations, and a few slow calls can block it for the
whole service.

**If you must keep a plain `ExecutorService`,** wrap it:

```java
@Bean(destroyMethod = "shutdown")
ExecutorService pool() {
    return ContextExecutorService.wrap(Executors.newFixedThreadPool(8), ContextSnapshotFactory.builder().build()::captureAll);
}
```

This also passes on other data that belongs to the thread and is registered for it, not only the trace.

**Also affected:** `new Thread()`, `parallelStream()`, and timers of your own.

### Kafka batch listeners start without the ID

**Why:** one batch holds messages of many requests, so there is no single ID for it. Spring Kafka does not trace batches.
Listeners that receive one message at a time need nothing.

**Fix:** continue the trace of each record. Add this class once per service:

```java
@Component
class TraceHeaders {

    private final Tracer tracer;
    private final Propagator propagator;
    private final ObservationRegistry observations;

    TraceHeaders(Tracer tracer, Propagator propagator, ObservationRegistry observations) {
        this.tracer = tracer;
        this.propagator = propagator;
        this.observations = observations;
    }

    /** The current trace as headers, to store or send with an event. */
    Map<String, String> current() {
        Map<String, String> headers = new HashMap<>();
        Span span = tracer.currentSpan();
        if (span != null) {
            propagator.inject(span.context(), headers, Map::put);
        }
        return headers;
    }

    /** Runs the work in the trace that the record came from, or in a new one if it carries none. */
    void continueFrom(ConsumerRecord<?, ?> record, Runnable work) {
        ReceiverContext<ConsumerRecord<?, ?>> context = new ReceiverContext<>((carrier, name) -> {
            Header header = carrier.headers().lastHeader(name);
            return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
        }, Kind.CONSUMER);
        context.setCarrier(record);
        Observation.createNotStarted("kafka.batch.record", () -> context, observations)
                .lowCardinalityKeyValue("topic", record.topic())
                .observe(work);
    }
}
```

<details>
<summary>Imports</summary>

```java
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.Kind;
import io.micrometer.observation.transport.ReceiverContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
```

</details>

Then use it in the listener:

```java
@KafkaListener(topics = "loans", batch = "true")
void onLoanEvents(List<ConsumerRecord<String, String>> records) {
    for (ConsumerRecord<String, String> record : records) {
        trace.continueFrom(record, () -> handle(record));
    }
}
```

Log lines, HTTP calls and `@Async` methods inside `handle` now belong to the right request. If you write all records to the
database in **one** statement, that statement belongs to no single request. Log the IDs next to it if you need them.

At startup you are warned about listener factories that are set to batches. That warning stays, as the library cannot see that
you have solved it. A listener with `batch = "true"` in its annotation is not noticed, so search your code for it.

### Events sent through our outbox library don't carry it yet

**Why:** the [outbox starter](../outbox-starter) saves the event, and another thread sends it later. By then the request is over.

**Fix:** save the trace with the event. An outbox message can hold headers, so pass `current()` of the class above:

```java
outbox.publish(new OutboxMessage("loans", loanId, "LOAN_DISBURSED", event, trace.current()));
```

The listener continues the trace by itself. A batch listener does so with `continueFrom`. This is tried with the real outbox
library and a real Kafka broker. The same works for any table of your own that holds work for later: store the headers in a
column.

### The other limits

| Limit | What to do |
|---|---|
| `new RestTemplate()` inside a method is not seen | Make it a bean. Any bean works, even one made with `new` |
| A service without the library passes nothing on | Add it there too. The next service starts a new ID otherwise |
| Only a share of traces is sent | Search the logs: they always have the ID. Or raise `sampling` |
| Callers can send an ID of their own (`traceparent`), and ask for the trace to be stored | Remove that header at your gateway for requests from the internet |
| `/actuator` is open to whoever can reach the service | Block it at the gateway |
| If the collector hangs, stopping the service takes up to 10 s longer | Allow for it in `terminationGracePeriodSeconds`. Requests are not slowed |
| RabbitMQ relies on Spring Boot's own support, and is not tested here with a real broker | Check one message in your test environment |

## 9. Add your own steps

HTTP calls, queries and messages appear in traces by themselves. Add a step where you want to see your business logic:

```java
Observation.createNotStarted("loan.eligibility", observations)
        .lowCardinalityKeyValue("product", "gold-loan") // few possible values: also a label in Prometheus
        .highCardinalityKeyValue("loan.id", loanId)     // many possible values: only in the trace
        .observe(() -> checkEligibility(loanId));
```

`observations` is an `ObservationRegistry`, which Spring injects. You get a step in the trace and the metric
`loan_eligibility_seconds`, with errors counted.

**Never use an ID, a name or an amount as a `lowCardinality` value.** Prometheus keeps a series for each different value, and
runs out of memory.

**In logs,** write the business number into the message, so that you can get from a loan to its trace:
`log.info("Loan {} approved", loanId)`.

## 10. Keep customer data out

| Place | What happens |
|---|---|
| Query strings of outgoing calls (`?pan=...`) | Removed from traces and metrics |
| User and password in an address | Removed |
| Values of SQL parameters (`?`) | Never recorded |
| A value inside a path, in SQL text, or in an error message | **Stays**, unless masked |
| Your own log messages | **Not changed** by this library |

For the last two, add [PII Shield](../pii-shield). Both libraries find each other without any setup. For numbers that only your
company uses, add a rule:

```java
@Bean
TraceValueMasker customerNumbers() {
    return value -> value.replaceAll("CUST-\\d+", "CUST-***");
}
```

It applies to traces, and to the paths in metrics. If a rule throws an exception, the value is dropped rather than sent.

**Write calls with a template.** It is safe, and gives one clean line in your metrics instead of one per customer:

```java
restTemplate.getForObject("http://kyc/customers/{id}", Customer.class, id);   // good
restTemplate.getForObject("http://kyc/customers/" + id, Customer.class);      // avoid
```

## 11. All settings

| Property | Environment variable | Default | Meaning |
|---|---|---|---|
| `observability.collector` | `OBSERVABILITY_COLLECTOR` | none | Address of the collector, OTLP over HTTP, usually port 4318. Without it no traces are sent |
| `observability.sampling` | `OBSERVABILITY_SAMPLING` | `0.1` | Share of requests whose trace is sent, from `0.0` to `1.0` |
| `observability.database` | `OBSERVABILITY_DATABASE` | `true` | Show database queries in traces |
| `observability.json-logs` | `OBSERVABILITY_JSONLOGS` | `false` | Write the console log as JSON |
| `observability.enabled` | `OBSERVABILITY_ENABLED` | `true` | `false` turns tracing and the metrics endpoint off |

A wrong value stops the start with a message that says what is expected.

**Spring Boot's own settings win.** The library only fills in what a service leaves open. Some that are useful:

| To | Set |
|---|---|
| Open more actuator endpoints | `management.endpoints.web.exposure.include: health,prometheus,info` |
| Put actuator on a port of its own | `management.server.port: 9090` |
| Leave out a noisy step | `management.observations.enable.<name>: false`, such as `tasks.scheduled` |
| Leave one database out of traces | `jdbc.excluded-data-source-bean-names: reportingDataSource` |
| Not trace Kafka listeners | `spring.kafka.listener.observation-enabled: false` |

## 12. Tests

Spring Boot switches tracing off in `@SpringBootTest`, so your tests stay fast and need no collector. There is no
`X-Trace-Id` header in them either. A test that needs tracing gets `@AutoConfigureObservability`.

## 13. Roll it out to many services

1. **Two services that call each other,** in a test environment. Search for one ID, and check that lines of both appear.
2. **Fix the startup warnings** of those two. Other services will have the same ones.
3. **The services of one important flow,** such as a loan disbursal, starting from the one that customers reach first.
4. **Show the ID on error screens,** and tell support to ask for it.
5. **All other services.** Services with and without the library work together, so there is no need to switch on one day.
6. **Then the collector and Tempo,** with `sampling: 0.1`.

Tell the team one thing: *"Copy the trace ID, search for it in Grafana."*

**To go back,** set `observability.enabled: false` and restart, or remove the dependency. Nothing is stored in your service.

## 14. Problems and solutions

| Problem | Cause and solution |
|---|---|
| No trace ID in the log lines | Your Logback pattern lacks `%X{traceId:-}`. See [chapter 4](#4-set-up-your-logs) |
| Some lines have no ID | Lines from startup belong to no request. Otherwise a thread of its own: see [chapter 8](#8-known-limits-and-how-to-close-them) |
| The next service shows a different ID | It lacks the library, or the client is not a bean, or a gateway between them removes the `traceparent` header |
| No `X-Trace-Id` header in the browser | CORS: add `exposedHeaders("X-Trace-Id")` |
| No `X-Trace-Id` header at all | `management.tracing.enabled` or `observability.enabled` is `false`, or it is a test |
| Logs are there, but no trace in Tempo | The request was not in the sampled share. Try `sampling: 1.0` in a test environment |
| Never any trace in Tempo | Check the address in the startup line. Port 4318 is right, 4317 is usually gRPC. Look for `Failed to export` in the service's log |
| `/actuator/prometheus` gives 404 | The service sets `management.endpoints.web.exposure.include` itself. Add `prometheus` |
| `/actuator/prometheus` gives 401 | Allow the path in your Spring Security setup |
| The start fails: `observability.collector must be an address like ...` | Add `http://` |
| "Service" is `unknown_service` in Tempo | Set `spring.application.name` |
| Code that expects a `HikariDataSource` bean fails | The bean is wrapped to trace queries. Use `dataSource.unwrap(HikariDataSource.class)`, or set `observability.database: false` |
| Every request appears twice | The OpenTelemetry Java agent or another tracing library runs as well. Keep one |
