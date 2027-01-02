# Observability Starter: design

**Status:** proposed, not built yet. Checked against the source of Spring Boot 3.5.16, the version the other libraries are tested with.

## Goal

A team adds one dependency, and its service can answer three questions in production:

1. **Is it healthy?** Request rate, errors and response times, per endpoint.
2. **Where did this request spend its time?** One trace through every service, database query and Kafka message.
3. **What did it log?** Every log line carries the trace ID, so you can go from a slow request to its logs.

No code changes. One setting: where to send traces.

## How a service uses it

```xml
<dependency>
  <groupId>io.github.nitesh123-nits</groupId>
  <artifactId>observability-spring-boot-starter</artifactId>
</dependency>
```

```yaml
observability:
  collector: http://otel-collector:4318
```

Without that setting the service still gets metrics and trace IDs in its logs. It only sends no traces.

## The main decision: build on Spring, add only what is missing

Spring Boot already contains most of this. The work left to every team is finding out which parts are off, or quietly do not work.

| | Spring Boot 3.5 by itself | With this library |
|---|---|---|
| Tracing libraries | Team picks and adds them | Included |
| Metrics for Prometheus | Library missing, endpoint hidden | `/actuator/prometheus` works |
| p95 and p99 response times | Off | On, with a small fixed set of time buckets |
| Trace ID in logs | On once tracing is there | Same |
| Trace ID in the response | No | `X-Trace-Id` header, so support can quote it |
| `@Async` methods | **Trace is lost** | Kept |
| `RestTemplate` bean made with `new` | **Trace is lost** | Kept |
| Kafka and RabbitMQ | Off | On |
| Feign clients | Needs one more library | Included when the service uses Feign |
| Database queries | Needs another project | Included, without parameter values |
| Health checks and metric scrapes | Fill up the traces | Left out |
| Query strings of outgoing calls | **Stored in traces** | Removed |

So this library is mostly defaults, plus a few small fixes. Spring, Micrometer and OpenTelemetry do the real work and keep being maintained by others.

### Alternatives

| | Good | Why not here |
|---|---|---|
| **OpenTelemetry Java agent** (`-javaagent`) | OpenTelemetry's own default choice. Covers more libraries, no dependency at all | Every deployment must be changed, not the service. It can clash with another agent. Our masking and defaults would need separate work |
| **OpenTelemetry's Spring Boot starter** | One dependency | OpenTelemetry recommends it mainly where the agent does not fit. Brings in alpha versions |
| **Spring Boot 4's `spring-boot-starter-opentelemetry`** | Official | Spring Boot 4 only, and still leaves the gaps in the table above |

**If one platform team controls all deployments, the agent is a serious option.** This library fits when each team owns its service and wants a dependency, which is the goal here. Never run both, or every request is traced twice. The library will detect the agent and switch its own tracing off.

## Architecture

```mermaid
flowchart LR
  subgraph S[Your service]
    A[Your code] --> O[Micrometer Observation]
    O --> M[Metrics]
    O --> T[Traces]
    A --> L[Logs with trace ID]
    T --> F[Remove query strings<br/>mask values]
  end
  F -- "sent in batches" --> C[OpenTelemetry Collector]
  L -- "read from stdout" --> C
  P[Prometheus] -- "reads /actuator/prometheus" --> M
  C --> TE[Tempo]
  C --> LO[Loki]
  TE --> G[Grafana]
  LO --> G
  P --> G
```

- **Traces are sent with OTLP,** the OpenTelemetry standard. Tempo, Jaeger, Datadog or others can receive them; only the collector changes.
- **Metrics are read by Prometheus.** It also notices when a service stops answering.
- **Logs stay on stdout** and are collected from there, as is usual in Kubernetes. Sending them directly would bypass PII Shield, which masks log lines when they are written.

### One request across services

```mermaid
sequenceDiagram
  participant App as Mobile app
  participant O as Order service
  participant P as Payment service
  participant K as Kafka
  participant N as Notification service
  App->>O: POST /orders
  Note over O: trace 4bf9... starts
  O->>P: POST /payments (traceparent: 4bf9...)
  P-->>O: 200
  O->>K: OrderPaid (traceparent: 4bf9...)
  O-->>App: 201, X-Trace-Id: 4bf9...
  K->>N: OrderPaid (traceparent: 4bf9...)
  Note over N: same trace, minutes later if need be
```

## Settings

All optional. Anything a service already sets itself, including Spring's own `management.*` properties, wins over this library.

| Property | Default | Meaning |
|---|---|---|
| `observability.collector` | none | Address of the collector, OTLP over HTTP. Nothing is sent without it |
| `observability.sampling` | `0.1` | Share of requests whose trace is sent. Use `1.0` in test environments |
| `observability.database` | `true` | Trace database queries |
| `observability.json-logs` | `false` | Write logs as JSON, which Loki and Elasticsearch read more easily |
| `observability.enabled` | `true` | Turns the whole library off |

JSON logs are off because adding a dependency must not change a log format that something may already be reading.

## Safety

This runs inside services that handle money, so these rules come before any feature.

1. **It never breaks the service.** Traces are sent in the background. If the collector is slow or down, traces are dropped and requests carry on. The waiting line is limited (2,048 entries), so memory does not grow.
2. **No customer data in traces.** Spring records the full address of outgoing calls, and a link such as `/kyc?pan=ABCDE1234F` would be stored in the trace. Query strings are removed, and the values passed to prepared SQL statements are not recorded. That leaves values inside a path (`/customers/ABCDE1234F`), written into the SQL text, or in an error message. PII Shield masks those when the service uses it, so use both.
3. **No customer data in metrics.** Labels use `/orders/{id}`, never `/orders/8812`. That also stops Prometheus from running out of memory.
4. **Only health and metrics are opened.** Not `env`, `heapdump` or `loggers`. If the service is reachable from the internet, `/actuator` must still be blocked at the gateway.
5. **The trace ID gives no access to anything.** It is random and only useful to people who can open Grafana.

## Telling the team what is missing

A trace that stops halfway is worse than none, because people trust it. So the service writes a short summary at startup:

```
Observability: traces to http://otel-collector:4318 (10%), metrics on /actuator/prometheus
  on:      web, RestTemplate, Kafka, database, @Async, @Scheduled
  check:   spring.application.name is not set, so this service will show up as "unknown_service"
  check:   two TaskDecorator beans exist, so @Async methods may lose the trace
```

## What it will not do

- **Threads you start yourself:** `CompletableFuture.supplyAsync(...)` without an executor, or `new Thread()`. The guide will show the one-line fix.
- **Clients created inside a method** with `new RestTemplate()`. Only beans can be fixed from outside.
- **Keep every failed request.** Whether to send a trace is decided when the request starts, before anyone knows it will fail. The collector can decide afterwards instead ("tail sampling"), if services send everything.
- **Dashboards and alerts** in production. The demo includes one dashboard to copy.
- **Run the collector, Tempo, Loki or Prometheus.** Your platform provides them.

## Cost to expect

- **More metrics.** Every endpoint and status gets one series per time bucket. That is why the buckets are few and fixed.
- **More traces.** Storage grows with traffic times `sampling`, and with the number of queries per request.
- **A little time per request.** To be measured in the build and published in the README, not guessed here.

## Build plan

| Step | Result |
|---|---|
| 1. Core | Dependencies, defaults, settings, startup summary |
| 2. Gaps | `@Async`, `RestTemplate`, Kafka, RabbitMQ, Feign, database |
| 3. Safety | Query strings removed, PII Shield connected, actuator calls left out, agent detected |
| 4. Demo | Two small services and Kafka, with Collector, Grafana, Tempo, Loki and Prometheus, started by one `docker compose up`. Buttons for a normal call, an async call, an error and a slow query |
| 5. Guide | README with setup, settings and limits |

**It is done when automated tests show that:**

- one trace ID covers HTTP, `@Async`, database and a real Kafka broker, across two services
- with the collector stopped, or accepting connections and never answering, requests stay fast
- a PAN in a query string or an SQL parameter never appears in an exported trace, and with PII Shield neither does one in a path, SQL text or error message
- a service's own settings win over every default
- a service without Kafka, a database or Feign starts normally
- requests whose trace is not sent still have a trace ID in their logs

## Open points

1. **Spring Boot version.** Free support for 3.5 ended in June 2026, and Spring Boot 4 renamed some of these properties. Proposal: build for 3.5 first, like the other libraries, and then support 4.
2. **Another agent.** If services already run Datadog, Dynatrace, New Relic or similar, use that agent or this library, not both.
3. **Our own outbox library.** It sends events later, from another thread, so the trace ends there. Fixing that means storing the trace ID with each event. Proposal: a separate step afterwards.

## References

- [Spring Boot: observability](https://docs.spring.io/spring-boot/3.5/reference/actuator/observability.html) and [tracing](https://docs.spring.io/spring-boot/3.5/reference/actuator/tracing.html)
- [Spring: OpenTelemetry with Spring Boot](https://spring.io/blog/2025/11/18/opentelemetry-with-spring-boot/)
- [OpenTelemetry: agent or starter](https://opentelemetry.io/docs/zero-code/java/spring-boot-starter/)
- [Datasource Micrometer](https://jdbc-observations.github.io/datasource-micrometer/docs/current/docs/html/), for database queries
- [Spring Boot 3.5.16, the last free release](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/)
