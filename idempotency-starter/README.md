# Idempotency Starter

Put `@Idempotent` on a controller method. A double click, app retry or gateway retry with the same `Idempotency-Key`
then runs once, and every repeat gets the first response. Java 17+, Spring Boot 3.x, MySQL 8 or PostgreSQL.

```java
@Idempotent
@PostMapping("/payments")
PaymentResponse pay(@RequestBody PaymentRequest request) { ... }
```

## Set up

1. Add the dependency.

   ```xml
   <dependency>
     <groupId>io.github.nitesh123-nits</groupId>
     <artifactId>idempotency-spring-boot-starter</artifactId>
     <version>0.2.0</version>
   </dependency>
   ```

2. Copy [`schema-mysql.sql`](idempotency-spring-boot-starter/src/main/resources/idempotency/schema-mysql.sql) or
   [`schema-postgresql.sql`](idempotency-spring-boot-starter/src/main/resources/idempotency/schema-postgresql.sql)
   into a Flyway or Liquibase migration.

3. Say who the caller is, so that one customer can never receive another's response. The default is the authenticated
   principal. For a header set by your gateway:

   ```java
   @Bean
   CallerResolver callerResolver() {
       return request -> request.getHeader("X-Customer-Id"); // only if clients cannot forge it
   }
   ```

4. The app creates one key **per customer intent**, when the confirm screen opens, and sends the same key on every retry.
   A new key on each retry protects nothing.

## What the client sees

| Situation | Response |
|---|---|
| First request | Normal response |
| Repeat after it finished | Same status and body, plus `Idempotency-Replayed: true` |
| Repeat while it is running | 409 `IDEMPOTENCY_IN_PROGRESS`, `Retry-After: 2` |
| Repeat after a 5xx or crash | 409 `IDEMPOTENCY_OUTCOME_UNKNOWN`: check the status, do not pay again |
| Same key, different request | 422 `IDEMPOTENCY_KEY_REUSED` |
| Key missing or malformed | 400 |
| Database unavailable | 503 `IDEMPOTENCY_STORE_UNAVAILABLE`: nothing was started |

Field order, spacing and `1000` against `1000.00` do not make a request "different". Requests that fail validation do
not use up the key. Declare an `IdempotencyErrorWriter` bean to answer in your own error format.

## How it works

```mermaid
stateDiagram-v2
    [*] --> IN_PROGRESS: primary-key insert wins
    IN_PROGRESS --> COMPLETED: response below 500 (stored)
    IN_PROGRESS --> INTERRUPTED: 5xx
    IN_PROGRESS --> [*]: exception in releaseOn
    COMPLETED --> [*]: deleted after retention
```

- **The database decides, not Redis.** The primary key lets exactly one request through. A Redis key can expire or be
  evicted, and a second payment gets in.
- **A 5xx means "unknown", not "failed".** The payment call may have timed out after money moved, so the handler never
  runs again by default.
- **A 4xx is a real answer** and is replayed, business rejections included.
- **The key is committed separately.** It stays taken even if your own transaction rolls back.
- **It fails at startup** if an `@Idempotent` method could not be protected (private, final, asynchronous).

## Options

```java
@Idempotent(
    operation = "loan-prepayment",               // stable name; default is method + path pattern
    releaseOn = ProviderNotCalledException.class, // proves nothing happened: the same key may be tried again
    onUnfinished = UnfinishedPolicy.RERUN)        // only if every step is safe to repeat
```

| Property (`idempotency.*`) | Default | Meaning |
|---|---|---|
| `header-name` | `Idempotency-Key` | |
| `table-name` | `idempotency_record` | |
| `lease` | `5m` | After this a running request is considered dead. Keep it above your slowest request |
| `retention` | `7d` | How long finished keys are kept. Keep it above the longest client or queue retry |
| `cleanup-interval` | `1h` | `0` disables deletion |

## Operations

These records need a person, or your reconciliation job, and are never deleted automatically:

```sql
SELECT id, operation, idempotency_key, created_at_ms FROM idempotency_record
WHERE status = 'INTERRUPTED'
   OR (status = 'IN_PROGRESS' AND locked_until_ms < UNIX_TIMESTAMP() * 1000);  -- MySQL
```

Check with the payment provider first. If nothing happened, delete the row and the key works again. If money moved,
leave the row and fix the order. Alert on this query, and on `Outcome unknown` in the logs.

## Limits: read before using it on payments

- **It protects one HTTP endpoint, not the whole flow.** Still put a unique constraint on your order or payment row, and
  send the provider a fixed reference (for example the order number). Queue consumers and scheduled jobs need their own guard.
- **The outcome is stored after your transaction commits.** A crash in between shows as unknown. It is never run twice.
- **Response bodies are stored** for the retention period, including any personal data in them. Return little, mask it
  ([pii-shield](../pii-shield) masks before this stores), and treat the table as sensitive.
- **Only the status, body, `Content-Type` and `Location` are replayed.** Other headers and cookies are not.
- **Not supported:** WebFlux, asynchronous or streamed responses, multipart uploads, and handlers that read the request
  stream themselves.
- **Server clocks** must agree to well within `lease`.
- A handler exception shown as a 4xx that was only temporary (such as 429) is replayed too. List it in `releaseOn`.

## Try it

```bash
mvn clean install
java -jar idempotency-sample/target/idempotency-sample-0.2.0-SNAPSHOT.jar

# run twice: the same paymentId comes back
curl -i localhost:8080/payments -H 'Content-Type: application/json' -H 'X-Customer-Id: C-1' \
  -H 'Idempotency-Key: tap-1' -d '{"loanId":"L-1","amount":2500.50}'
```

The tests run against H2, and against MySQL 8 and PostgreSQL 16 when Docker is available.
