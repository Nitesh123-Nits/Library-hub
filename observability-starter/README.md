# Observability Starter

One dependency, and every log line of a request carries the same **trace ID**, in every service it goes through.
Search for that ID in Grafana and you see the whole story of one request, instead of scattered lines.

Add one setting, and you also get traces: a timeline that shows which service, query or Kafka message was slow or failed.
Java 17+, Spring Boot 3.5.

**[Full guide](GUIDE.md)**: setup, incidents, traces, metrics, every limit with its fix, and troubleshooting. [Design](DESIGN.md): why it is built this way.

```
order-service    INFO  Order received                                  traceId 4bf92f35...
order-service    INFO  Order 1001 saved, asking for the payment        traceId 4bf92f35...
payment-service  INFO  Payment for order 1001 started                  traceId 4bf92f35...
payment-service  ERROR The bank refused the connection                 traceId 4bf92f35...
order-service    ERROR Order failed: 503                               traceId 4bf92f35...
```

## Step 1: trace IDs in the logs you already have

```xml
<dependency>
  <groupId>io.github.nitesh123-nits</groupId>
  <artifactId>observability-spring-boot-starter</artifactId>
  <version>0.2.0</version>
</dependency>
```

See [how to reach the package](../README.md#use-a-library), or run `mvn clean install` here and use `0.2.0-SNAPSHOT`.
Make sure `spring.application.name` is set. That is all: no code, no new server.

**If the service has its own `logback-spring.xml`,** add `%X{traceId:-}` to the pattern. The service warns you at startup if
the ID is missing from a log.

**Add it to every service that a request goes through.** One service without it passes no ID on, and the next one starts a new one.

### Solve an incident with it

1. Take the trace ID from the `X-Trace-Id` response header, from a customer's error screen, or from any log line.
2. In Grafana, open **Explore**, choose Loki, and search all services at once:

   ```
   {namespace="prod"} |= "4bf92f3577b34da6a3ce929d0e0e4736"
   ```

   Replace `namespace="prod"` with a label that your logs have.

Show the ID on error screens of your app. Then a complaint comes with the exact request.

## Step 2: traces

Traces need two things next to your Grafana: an OpenTelemetry Collector and Tempo. The [demo](demo) has a small working
setup of both. Then tell each service where the collector is:

```yaml
observability:
  collector: http://otel-collector:4318
```

## Step 3: metrics

`/actuator/prometheus` is ready for Prometheus: requests, errors, response times in buckets for p95 and p99, database
connections, memory, threads. The demo has a Grafana dashboard to copy: [services.json](demo/grafana/dashboards/services.json).

## Settings

All optional. Whatever a service sets itself, including Spring's `management.*` properties, wins.

| Property | Default | Meaning |
|---|---|---|
| `observability.collector` | none | Address of the collector, OTLP over HTTP. Without it no traces are sent |
| `observability.sampling` | `0.1` | Share of requests whose trace is sent. Logs have a trace ID either way |
| `observability.database` | `true` | Show database queries in traces |
| `observability.json-logs` | `false` | Write the console log as JSON, so Loki can filter by level, service or trace |
| `observability.enabled` | `true` | Turns tracing and the metrics endpoint off |

## What is followed

| | |
|---|---|
| Incoming requests | Spring MVC and WebFlux. `/actuator` is left out |
| `RestTemplate`, `RestClient`, `WebClient` | Every bean, also one made with `new RestTemplate()` |
| Feign | Yes. Add `io.github.openfeign:feign-micrometer` to see each call's duration as well |
| `@Async` | Every `ThreadPoolTaskExecutor` and `SimpleAsyncTaskExecutor` bean. A decorator of your own keeps working |
| Kafka | Every `KafkaTemplate` and listener factory bean |
| RabbitMQ | The template and listeners that Spring Boot creates |
| Database | Every `DataSource` bean: the SQL text, without parameter values |
| `@Scheduled` | Each run gets its own ID |

## Customer data

Spring records the full address of outgoing calls. `"/kyc?pan=" + pan` would put the PAN into the trace, and even into a
Prometheus label. This library removes query strings and passwords in addresses from both, and never records SQL parameters.

**What is left** is data inside a path (`/customers/ABCPE1234F`), written into the SQL text, or in an error message. Use
[PII Shield](../pii-shield) as well: its rules are then applied there too. Or add your own:

```java
@Bean
TraceValueMasker customerNumbers() {
    return value -> value.replaceAll("CUST-\\d+", "CUST-***");
}
```

Logs themselves are not changed by this library. PII Shield masks those.

## Limits: read before relying on it

- **`CompletableFuture.supplyAsync()` without an executor loses the ID.** Pass an executor bean. [How](GUIDE.md#completablefuturesupplyasync-without-an-executor-loses-the-id)
- **Clients created inside a method** with `new RestTemplate()` are not seen. Make them beans.
- **Kafka batch listeners start without the ID.** Continue it for each record. [How](GUIDE.md#kafka-batch-listeners-start-without-the-id)
- **Events sent through our [outbox library](../outbox-starter) don't carry it yet.** Save it with the event, one more argument. [How](GUIDE.md#events-sent-through-our-outbox-library-dont-carry-it-yet)
- **Only 10% of traces are sent,** so a failed request may have logs but no trace. Raise `sampling` if your storage allows.
- **Callers can send their own trace ID** (`traceparent` header), and ask for the trace to be stored. Remove that header
  at your gateway for requests from the internet.
- **Block `/actuator` at the gateway** if the service can be reached from the internet.
- **If the collector hangs, stopping the service takes up to 10 seconds longer.** Requests are never slowed.
- **RabbitMQ** relies on Spring Boot's own support and is not tested here with a real broker. Kafka is.

**Cost:** about 0.025 ms per request, measured with a request that does nothing else (median 0.20 ms without and 0.22 ms with
the library, on a GitHub Actions machine).

In tests, Spring Boot switches tracing off. Use `@AutoConfigureObservability` on a test that needs it.

## Try it

**On its own,** with only Java. Buttons for a normal, a slow and a failing order show the log lines of one trace ID:

```bash
java -jar observability-playground.jar      # from the release page
# or from source:
mvn clean install && java -jar observability-sample/target/observability-playground.jar
```

Then open http://localhost:8080.

**With everything,** in Docker: two services, Kafka, Collector, Tempo, Loki, Prometheus and Grafana.

```bash
cd demo
docker compose up --build
```

Open http://localhost:8080, press a button, and follow the link to the trace in Grafana. If a part is missing, press
refresh: traces arrive a few seconds later. From there you can jump to the log
lines. The dashboard is at http://localhost:3000. Stop it with `docker compose down --volumes`.
