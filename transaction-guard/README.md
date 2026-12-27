# Transaction Guard

Finds the bug that empties a database connection pool: calling another system while a transaction is open.
It **fails your tests**, and **warns in production**. Java 17+. Tested with Spring Boot 3.5; needs at least 3.2, and does not support 4.x yet.

```java
@Transactional
public void disburse(Loan loan) {
    loans.save(loan);
    bank.transfer(loan);      // 2 seconds, holding one of your 10 connections
    loan.markPaid();
}
```

```
Remote call while a database transaction is open: HTTP POST https://bank.example.com
  transaction: com.example.LoanService.disburse (active, begun 12 ms ago)
  called from: com.example.BankClient.transfer(BankClient.java:27)
               com.example.LoanService.disburse(LoanService.java:41)
  what to do:  call before the transaction begins or after it ends. While you wait, the connection is taken from the
               pool; and a rollback cannot undo the call
```

Two things go wrong in that method. When the bank is slow, every waiting customer keeps a connection, and soon the whole
service stops, even pages that never call the bank. And if the commit fails, the money has still been sent.

## Set up

Add one dependency. There is nothing to configure.

```xml
<dependency>
  <groupId>io.github.nitesh123-nits</groupId>
  <artifactId>transaction-guard-spring-boot-starter</artifactId>
  <version>0.2.0</version>
</dependency>
```

See [how to reach the package](../README.md#use-a-library), or run `mvn clean install` here and use `0.2.0-SNAPSHOT`.
Now run your existing tests.

## What it sees

| Client | Covered |
|---|---|
| `RestClient`, `WebClient` | When made with Spring Boot's injected builder |
| `RestTemplate` | Every bean, and everything made with `RestTemplateBuilder` |
| Spring Cloud OpenFeign | All clients |
| `KafkaTemplate` | Producers from a `DefaultKafkaProducerFactory` bean, unless they are transactional |
| S3, gRPC, mail, vendor SDKs, `java.net.http` | When you mark them, as below |

```java
@RemoteCall("S3")                       // on a bean's class or method
class DocumentStorage { ... }

transactionGuard.check("SMTP");         // or by hand, just before the call
```

It also catches two cases that `TransactionSynchronizationManager.isActualTransactionActive()` gets wrong or cannot tell apart:

- **A suspended transaction.** Moving the call to a `NOT_SUPPORTED` method does not help: the outer transaction waits, and
  keeps its connection.
- **After-commit listeners.** In `@TransactionalEventListener(phase = AFTER_COMMIT)` the data is committed, but the
  connection is returned only when all callbacks have finished. Add `@Async`, or another thread.

## How to fix a finding

| Situation | Do this |
|---|---|
| You need the answer before saving | Call first, then begin the transaction |
| You must save before calling, as with payments | Save as PENDING and commit, call, then save the result in a second transaction |
| You are telling others what happened | Save an event in the same transaction. See [outbox-starter](../outbox-starter) |

```java
public void disburse(Loan loan) {
    Long id = transaction.execute(status -> loans.savePending(loan));
    bank.transfer(id);
    transaction.executeWithoutResult(status -> loans.markPaid(id));
}
```

Taking `@Transactional` off a method is not enough if its caller has one. If the process dies between the two transactions,
the loan stays PENDING, so a job must look for old ones and ask the bank.

## Settings

| `transaction-guard.*` | Default | Meaning |
|---|---|---|
| `mode` | `auto` | `auto` fails in tests and warns elsewhere. Or `warn`, `fail`, `off` |
| `check-after-commit` | `true` | Also report calls from after-commit callbacks |
| `ignored-transactions` | none | Names to skip: `"*.LegacyService.*"` |
| `ignored-calls` | none | Calls to skip: `"HTTP * http://localhost*"` |
| `repeat-warning-after` | `1h` | How long to stay quiet about the same finding |

**In an old project**, start with `mode: warn`, or list the known cases under `ignored-transactions`, and shorten the list
over time. New mistakes then fail at once.

**In production**, it only logs. With Micrometer it also counts every finding in `transaction.guard.violations`. For your own
alert, declare a `ViolationListener` bean.

## In tests

- A finding throws `RemoteCallInTransactionError`. It is an `Error`, so `catch (Exception e)` does not hide it.
- If something hides it anyway, the test still fails when it ends. Spring itself hides errors from after-commit listeners.
- A test that makes the mistake on purpose must call `transactionGuard.clear()`.
- **A test with its own `@Transactional` sees less.** Your service then joins the test's transaction, which is ignored.
  Leave `@Transactional` off tests that should find this bug.

## Limits: read before relying on it

- **It sees code that runs,** not all code. A path without a test is reported only in production.
- **Clients it does not know are missed:** `RestClient.create()`, `WebClient.create()`, raw sockets and SDKs, unless marked.
- **It works per thread.** A call on another thread is missed even if the transaction waits for it. This includes Feign with
  a time-limiting circuit breaker.
- **With lazy connections** (`LazyConnectionDataSourceProxy`) a call before the first SQL holds no connection yet. It is
  still reported, because a rollback still cannot undo it.
- **Reactive transactions** are not followed.
- `@RemoteCall` needs a Spring bean and a method that is not private or final.
- **Findings never contain a path or query,** which may hold personal data. Use *called from* to locate the call.
- Do not use `fail` in production: it turns a slow request into a failed one.

## Try it

The playground runs 20 customers against a pool of 5 connections, the wrong way and the right way:

```bash
java -jar transaction-guard-playground.jar      # from the release page
# or from source:
mvn clean install && java -jar transaction-guard-sample/target/transaction-guard-playground.jar
```

Then open http://localhost:8080.
