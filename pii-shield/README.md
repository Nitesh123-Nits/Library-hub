# PII Shield

Keeps PAN, Aadhaar, mobile, account and card numbers, OTPs and tokens out of logs and API responses.
Add one dependency to a Spring Boot 3 service. Java 17+.

```
before: Received LoanApplicationRequest[customerName=Asha Rao, pan=ABCPE1234F, mobile=9876543210, ...]
after:  Received LoanApplicationRequest[customerName=A*** R***, pan=XXXXXX234F, mobile=XXXXXX3210, ...]
```

## Try it

The [playground](pii-shield-sample) is a small app with a web page that shows your input next to the real logs, API
response and partner call. See its [guide](pii-shield-sample/README.md).

## Use it

```xml
<dependency>
  <groupId>io.github.nitesh123-nits</groupId>
  <artifactId>pii-shield-spring-boot-starter</artifactId>
  <version>0.2.0</version>
</dependency>
```

See [how to reach the package](../README.md#use-a-library), or run `mvn clean install` here and use `0.2.0-SNAPSHOT`.

**Logs** need no code. **Responses** are masked where you say so:

```java
record CustomerResponse(String id,
                        @Sensitive(PiiType.PAN) String pan,
                        @Sensitive(PiiType.ACCOUNT_NUMBER) String accountNumber) {}
```

**Anything else**: inject `PiiMasker` and call `mask(text)`, for example before storing a partner's raw response.

## How it works

```mermaid
flowchart LR
  L[log.info ...] --> E[Logback encoder] --> M1[MaskingEncoder] --> O[console / file]
  C[Controller DTO] --> J[MVC-only ObjectMapper copy] --> R[masked response]
  C2[RestTemplate / Kafka / Redis] --> S[shared ObjectMapper] --> P[real values]
```

- **Logs are masked after formatting.** So arguments, MDC values, stack traces and structured JSON are all covered.
- **Two passes.** Field names first (`accountNumber=...`), then shapes (PAN, mobile, ...). Aadhaar and card numbers
  must pass their check digit, which avoids masking most ordinary long numbers.
- **Only MVC responses are masked.** The shared `ObjectMapper` is never changed; otherwise a credit bureau could receive
  a masked PAN.
- **It fails closed.** If masking throws, the log line is dropped and replaced by a notice.

## Settings

| Property (`pii-shield.*`) | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Master switch |
| `keys.<type>` | – | Extra field names, e.g. `keys.account-number: [beneAcc]` |
| `ignored-keys` | – | Field names to stop treating as sensitive |
| `disabled-patterns` | – | Types not detected by shape, e.g. `[mobile]` |
| `custom-patterns[].type` / `.regex` | – | Your own shapes |
| `logging.enabled` | `true` | Log masking |
| `logging.fail-on-uncovered-appender` | `false` | Stop startup if an appender cannot be masked |
| `web.enabled` | `true` | Response masking |

Types: `PAN AADHAAR MOBILE ACCOUNT_NUMBER CARD_NUMBER GOVERNMENT_ID EMAIL UPI_ID NAME DATE_OF_BIRTH ADDRESS SECRET`

## Limits: read before relying on it

- **Safety net, not permission to log PII.** Names, addresses and account numbers have no recognisable shape. They are
  caught only next to a known field name. `log.info("customer {}", name)` still leaks.
- **Appenders that do not write through a Logback encoder are not covered**, such as OpenTelemetry, Loki4j or socket
  appenders. A warning is logged at startup. Set `fail-on-uncovered-appender: true` in production.
- **Traces, metrics, request-body dumps by gateways, and database columns** are out of scope.
  For traces and metrics, add the [Observability Starter](../observability-starter), which uses these masking rules.
- **Reloading `logback.xml` at runtime** (`scan="true"`) removes the masking until restart.
- **Response masking covers Spring MVC with Jackson 2 JSON.** WebFlux, XML and plain `String` bodies are not masked.
- `@Sensitive` numbers become JSON strings, and it cannot share a field with a custom `@JsonSerialize`.
- **A 10-digit ID starting with 6-9 looks like a mobile number** and is masked in logs. Use `disabled-patterns` if needed.
- Built for Spring Boot 3.x. Boot 4 (Jackson 3, moved packages) needs a port.

Ask your security team to approve the masking format, especially which digits stay visible.

## Roll out

1. Run one low-risk service in a test environment and search its logs for real-looking PANs and mobile numbers.
2. Add your partners' field names under `keys`.
3. Load test: masking adds CPU per log line.
4. Turn on `fail-on-uncovered-appender`, then move service by service.
