# Migration Guard

Finds SQL migrations that would lock a large MySQL table, or break the version that is still running during a deployment.
You find out in the build, not at 2 a.m. For Flyway or any folder of `.sql` files. Java 17+, no other dependencies.

```
V42__widen_amount.sql:1  change-column-type on loan (blocks writes)
    Changing a column can copy the whole table, and nobody can write to it meanwhile. Whether it does depends on the old type.
    Instead: Add ", ALGORITHM=INPLACE, LOCK=NONE". MySQL then refuses at once instead of blocking, in your test database too. ...
```

## Set up

```xml
<dependency>
  <groupId>io.github.nitesh123-nits</groupId>
  <artifactId>migration-guard-core</artifactId>
  <version>0.2.0</version>
  <scope>test</scope>
</dependency>
```

See [how to reach the package](../README.md#use-a-library), or run `mvn clean install` here and use `0.2.0-SNAPSHOT`.
Then add one test:

```java
@Test
void migrationsAreSafeToDeploy() {
    new MigrationGuard()
            .startingAfter("41")   // scripts up to 41 are already in production
            .check(Path.of("src/main/resources/db/migration"));
}
```

**Without Java code**, in any pipeline. The exit code is 1 when something was found, and 2 when it could not check:

```bash
java -jar migration-guard-core-0.2.0.jar src/main/resources/db/migration --starting-after 41
```

## What it finds

| Rule | Risk |
|---|---|
| `change-column-type` | May block writes while the table is copied |
| `drop-primary-key` | Blocks writes, unless the new key is added in the same statement |
| `add-foreign-key` | Blocks writes, unless `foreign_key_checks` is off |
| `add-fulltext-or-spatial-index` | Blocks writes |
| `add-auto-increment-column` | Blocks writes |
| `add-stored-column` | Blocks writes |
| `add-check-constraint` | Blocks writes, unless `NOT ENFORCED` |
| `convert-character-set` | Blocks writes |
| `change-partitioning`, `change-engine` | Blocks writes |
| `drop-column`, `drop-table` | The running version may still use it |
| `rename-column`, `rename-table` | The running version uses the old name |
| `add-required-column` | `NOT NULL` without a default: the running version's inserts fail |
| `add-unique-index` | Fails during the deployment if there are duplicates |
| `change-all-rows` | `UPDATE` or `DELETE` without `WHERE`: one huge transaction |
| `truncate-table` | Data is gone |

Every finding says what to do instead.

**Not reported:** adding a column or an ordinary index, which MySQL 8 does online, and anything done to a table that the same
script has just created.

The *blocks writes* rules are not taken on trust. Every build runs each of them on real MySQL 8.0 and 8.4 with `LOCK=NONE`,
and checks that MySQL refuses.

## When a statement is safe here

Say why, in a comment above it. The reason is required, and reviewers will see it:

```sql
-- migration-guard: allow drop-column because version 1.4 stopped using it
ALTER TABLE loan DROP COLUMN note;
```

It counts for one rule on one statement. To switch a rule off everywhere: `new MigrationGuard().without(Rule.TRUNCATE_TABLE)`.

**The best answer to `change-column-type`** is a promise that MySQL checks itself:

```sql
ALTER TABLE customer MODIFY name VARCHAR(200), ALGORITHM=INPLACE, LOCK=NONE;
```

Some changes, such as a slightly longer `VARCHAR`, really are online, and this one runs. If not, MySQL refuses at once, whatever
the size of the table, so your local or test database shows it before production does.

## Limits: read before relying on it

- **MySQL 8 with InnoDB only.** For PostgreSQL, use [Squawk](https://squawkhq.com).
- **It reads scripts, not your database.** It does not know table sizes, so it also reports a tiny table. Allow that with a reason.
- **`UPDATE` and `DELETE` with a `WHERE` or a `JOIN` are not reported,** even if they match millions of rows.
- **Not seen:** Java migrations, Liquibase XML or YAML, and SQL inside procedures or `PREPARE`.
- **A table created by an earlier script of the same release** is treated as an existing one.
- **Even an online change waits** for transactions that use the table, and new queries queue behind it. Before the change, run
  `SET lock_wait_timeout = 5`, so that it gives up instead of stopping the service.
- **An online index build still uses disk and CPU,** and can make replicas fall behind.

## Try it

The playground checks whatever you paste into a page:

```bash
java -jar migration-guard-playground.jar      # from the release page
# or from source:
mvn clean install && java -jar migration-guard-sample/target/migration-guard-playground.jar
```

Then open http://localhost:8080.
