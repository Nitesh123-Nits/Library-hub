# Outbox and Inbox

Publishes Kafka events reliably from a Spring Boot service, and lets consumers handle each one once.
Java 17+, Spring Boot 3.x, Kafka, MySQL 8 or PostgreSQL.

**The problem.** `kafkaTemplate.send()` inside `@Transactional` can publish an event for a disbursal that then rolls back.
Sending after the commit can lose the event if the process dies in between.

**Producer:** the event is saved in the same transaction as your data, and a background relay sends it.

```java
@Transactional
public void disburse(String loanId, BigDecimal amount) {
    loans.markDisbursed(loanId);
    outbox.publish(new OutboxMessage("loan-events", loanId, "LOAN_DISBURSED", new LoanDisbursed(loanId, amount)));
}
```

**Consumer:** the event ID is saved in the same transaction as the work, so a repeat is skipped.

```java
@KafkaListener(topics = "loan-events", groupId = "ledger")
void onLoanEvent(ConsumerRecord<String, String> record) {
    inbox.processOnce("ledger", OutboxHeaders.eventId(record), () -> ledger.post(...));
}
```

## Set up

1. Add the dependency. Your normal `spring.kafka.*` connection settings are used.

   ```xml
   <dependency>
     <groupId>io.github.nitesh123-nits</groupId>
     <artifactId>outbox-spring-boot-starter</artifactId>
     <version>0.2.0</version>
   </dependency>
   ```

2. Copy [`schema-mysql.sql`](outbox-spring-boot-starter/src/main/resources/outbox/schema-mysql.sql) or
   [`schema-postgresql.sql`](outbox-spring-boot-starter/src/main/resources/outbox/schema-postgresql.sql) into a migration.

3. **In consumers, configure a dead-letter topic.** By default Spring Kafka retries a failing event a few times, then logs
   it and moves on. For money that is a lost event. See `errorHandler` in the
   [sample](outbox-sample/src/main/java/io/libraryhub/outbox/sample/SampleApplication.java).

## What you can rely on

| Situation | Result |
|---|---|
| Your transaction rolls back | No event |
| The process dies after the commit | The event is sent after a restart, or by another instance |
| The process dies after sending, before marking it sent | Sent twice; the inbox skips the second |
| Kafka is down | Events wait in the table and are retried for ever, with pauses growing to 5 minutes |
| One event keeps failing | Only later events with the **same key** wait |
| Several instances run | One sends at a time. Another takes over within `lease` if it dies, at once on a clean shutdown |

```mermaid
sequenceDiagram
    participant S as Service
    participant D as Database
    participant R as Relay
    participant K as Kafka
    participant C as Consumer
    S->>D: data + event, one commit
    R->>D: read due events
    R->>K: send, wait for all in-sync replicas
    R->>D: mark as sent
    K->>C: deliver, possibly twice
    C->>D: event ID + work, one commit
```

## Settings

| Property (`outbox.*`) | Default | Meaning |
|---|---|---|
| `relay-enabled` | `true` | `false` on instances that should only write events |
| `poll-interval` | `500ms` | Pause when there is nothing to send; the usual extra delay |
| `batch-size` | `200` | Most events read at once |
| `send-timeout` | `10s` | How long Kafka may take to confirm |
| `lease` | `60s` | Silence after which another instance takes over. At least 5 × `send-timeout` |
| `max-backoff` | `5m` | Longest pause between attempts |
| `max-payload-bytes` | `900000` | Larger events are refused. Keep it below the topic's limit |
| `outbox-retention` | `3d` | How long sent events are kept |
| `inbox-retention` | `30d` | **Must exceed the topic's retention**, or a replayed topic is handled twice |

## Operations

Alert on the gauge `outbox.oldest.unpublished.age` (seconds, needs Actuator). It rises when Kafka is down, an event is
stuck, or no relay runs. To see why:

```sql
SELECT id, topic, message_key, event_type, attempts, last_error FROM outbox_event
WHERE published_at_ms IS NULL AND attempts > 0 ORDER BY id;
```

## Limits: read before relying on it

- **The inbox protects database work only.** An SMS or partner call inside `processOnce` can still happen twice. Give
  partners a fixed reference.
- **Order holds per key,** and only if changes to one key take turns in your database, for example by locking the loan row.
  A relay that freezes for longer than `lease` can also send late. Consumers should still tolerate an old event.
- **One thread sends for the whole service.** Different keys go out together, but each key waits for Kafka between its own
  events. Use many keys. For very high volumes, look at Debezium instead.
- **Payloads are stored in plain text** for `outbox-retention`. Send IDs and amounts, not personal data.
- **Consumers must be idempotent in what they decide too:** the inbox stops the same event, not two different events that
  ask for the same thing.
- Server clocks must agree to well within `lease`.

## Try it

```bash
docker run -d -p 9092:9092 apache/kafka:3.9.1
mvn clean install
java -jar outbox-sample/target/outbox-sample-0.2.0-SNAPSHOT.jar

curl -X POST 'localhost:8080/loans/L-1/disburse?amount=50000'
curl localhost:8080/ledger
```

The tests run on H2, and on MySQL 8, PostgreSQL 16 and Kafka 3.9 when Docker is available.
