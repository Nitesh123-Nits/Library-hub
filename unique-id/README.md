# Unique ID

Generates unique IDs in the length **you** need, from **4 to 128 characters**. You say what your column or partner accepts.
The library uses the shortest safe length in that range, or refuses at startup and says what would be safe.
Java 17+. Works with Spring Boot 3.x, or without Spring.

```yaml
unique-id:
  generators:
    loan:
      prefix: LN
      min-length: 10
      max-length: 20
```

```java
String id = uniqueIds.next("loan");   // LNR45XBFNJWSJHFNWZ
```

## Quick start with Spring Boot

1. Add the dependency. See [how to reach the package](../README.md#use-a-library), or run `mvn clean install` here and
   use `0.2.0-SNAPSHOT`.

   ```xml
   <dependency>
     <groupId>io.github.nitesh123-nits</groupId>
     <artifactId>unique-id-spring-boot-starter</artifactId>
     <version>0.2.0</version>
   </dependency>
   ```

2. Use it. Without any configuration, `uniqueIds.next()` gives 16 characters.

   ```java
   @Service
   class LoanService {
       private final IdGenerator loanIds;

       LoanService(UniqueIds ids) {
           this.loanIds = ids.generator("loan"); // a wrong name stops startup
       }

       Loan create(...) { return new Loan(loanIds.nextId(), ...); }
   }
   ```

**Without Spring**, use `unique-id-core`, which has no dependencies:

```java
IdGenerator loanIds = IdGenerator.builder().prefix("LN").length(10, 20).build(); // create once and share
String id = loanIds.nextId();
```

## Choose the size

| You have | Set |
|---|---|
| A range, such as "10 to 20 characters" | `min-length: 10`, `max-length: 20` |
| An exact size | `length: 16` |
| Only a maximum, such as `VARCHAR(30)` | `max-length: 30` |
| No requirement | nothing |

The length **includes the prefix**. Every ID from one generator has the same length.

### How long is long enough?

Shortest safe length for random IDs, without a prefix. "Safe" means less than a one-in-a-million chance that **even one**
repeat ever happens among all of them.

| `alphabet` | Characters | 1 million IDs | 1 billion IDs (default) | 1 trillion IDs | 1 billion, checked by database |
|---|---|---|---|---|---|
| `digits` | 0-9 | 18 | 24 | 30 | 11 |
| `hex` | 0-9 a-f | 15 | 20 | 25 | 10 |
| `base32` (default) | 0-9 A-Z without I, L, O, U | 12 | 16 | 20 | 8 |
| `base36` | 0-9 A-Z | 12 | 16 | 20 | 8 |
| `base62` | 0-9 A-Z a-z | 10 | 14 | 17 | 7 |

If you ask for less, the application does not start:

> unique-id.generators.bank: 1,000,000,000 RANDOM IDs of 10 different characters need a length of at least 24, but the
> maximum is 12. 12 characters are safe for about 1,414 IDs. Allow a longer ID, use more characters, lower expectedIds, or
> use checkedByDatabase with a unique constraint.

### When the partner allows only a short ID

A bank that accepts 12 digits is common. Such IDs *will* repeat sooner or later, so let the database refuse a repeat
and try again:

```yaml
bank-reference:
  alphabet: digits
  length: 12
  checked-by-database: true
```

```java
String reference = bankReferences.nextId(id -> repository.tryInsert(id)); // false means: already taken
```

`tryInsert` must insert into a column with a **unique constraint** and return false on a duplicate-key error. Looking first
and inserting later is not enough: two requests can both see it as free. With PostgreSQL, or inside a JPA transaction, a
failed insert ends the transaction, so make each attempt in a transaction of its own.

## Choose the kind

| `strategy` | Looks like | Choose it for | Be aware |
|---|---|---|---|
| `random` (default) | `R45XBFNJWSJHFNWZ` | IDs that customers or partners see | Random order in the database index |
| `time-ordered` | `1MAVRQPM79WZ4AZY163T` | Primary keys and events: newer sorts later | Shows when it was made. 17 to 29 characters by default. Order is by millisecond |
| `snowflake` | `0395558628280504320` | `BIGINT` keys | Always 19 digits plus prefix. Every running instance needs its own `node-id` |

For the bare snowflake number, use `SnowflakeIdGenerator.nextLong()`. Send it to browsers as text, because JavaScript
rounds numbers this large.

**About `node-id`.** Two instances with the same one *will* produce equal IDs. In Kubernetes, use a StatefulSet and its pod
number, not a Deployment. If you cannot guarantee this, use `time-ordered`, which needs no coordination.

## All settings

| `unique-id.generators.<name>.*` | Default | Allowed |
|---|---|---|
| `strategy` | `random` | `random`, `time-ordered`, `snowflake` |
| `prefix` | none | Up to 20 letters, digits, `-`, `_` |
| `length` | – | 4 to 128. Use this **or** the next two |
| `min-length`, `max-length` | 4, 128 | 4 to 128 |
| `alphabet` | `base32` | `digits`, `hex`, `base32`, `base36`, `base62` |
| `custom-characters` | – | Your own set, such as `"ACDEFGHJKMNPQRTWXY34679"` |
| `expected-ids` | 1 billion | How many will ever be made, by all instances |
| `peak-per-second` | 10,000 | Busiest second, by all instances. `time-ordered` only |
| `checked-by-database` | `false` | `true` allows shorter IDs, as above |

`unique-id.node-id` (0 to 1023) is shared by all generators. A generator named `default` replaces the one behind `uniqueIds.next()`.

## Limits: read before relying on it

- **Keep a unique constraint in the database anyway.** It costs little and also catches mistakes, such as a copied `node-id`.
- **Random IDs are not mathematically impossible to repeat,** only extremely unlikely while your `expected-ids` holds.
- **`base62` needs a case-sensitive column.** MySQL's default collation treats `aB` and `Ab` as the same ID. Use
  `COLLATE utf8mb4_bin`, or stay with `base32`.
- **An ID is not a password.** Always check that the caller may see the record.
- **Store digits as text.** They can start with 0.
- **IDs are not consecutive.** For gap-free invoice numbers, use a database sequence table instead.
- **An ID does not stop a double payment.** For that, see [idempotency-starter](../idempotency-starter).
- Snowflake waits when an instance needs more than 4,096 IDs in a millisecond, and stops with an error if the server clock
  jumps back by more than 2 seconds. It cannot notice a jump that happened while the application was stopped.

## Try it

The playground is a page where you choose the size and see the IDs, or the reason they are refused. It also writes the
matching `application.yml`. It needs only Java 17:

```bash
java -jar unique-id-playground.jar      # from the release page
# or from source:
mvn clean install && java -jar unique-id-sample/target/unique-id-playground.jar
```

Then open http://localhost:8080. Add `--server.port=8090` if that port is taken.
