# Audit Trail

Put `@Audited` on a service method. Who did it, why, and what changed are then saved **in the same transaction** as the
change. Rows are signed and chained, so edits made directly in the database can be detected.
Java 17+, Spring Boot 3.x, MySQL 8 or PostgreSQL.

```java
@Transactional
@Audited(action = "LIMIT_CHANGED", entityType = "LOAN", entityId = "#loanId", reason = "#reason")
public void changeLimit(String loanId, BigDecimal newLimit, String reason) { ... }
```

```json
{"sequence": 12, "actor": {"type": "OPERATIONS_USER", "id": "ops-7"}, "action": "LIMIT_CHANGED", "entityId": "L-1",
 "reason": "salary revised", "changes": "{\"creditLimit\":{\"from\":50000.00,\"to\":75000}}"}
```

## Set up

1. Add the dependency.

   ```xml
   <dependency>
     <groupId>io.github.nitesh123-nits</groupId>
     <artifactId>audit-trail-spring-boot-starter</artifactId>
     <version>0.2.0</version>
   </dependency>
   ```

2. Copy [`schema-mysql.sql`](audit-trail-spring-boot-starter/src/main/resources/audit-trail/schema-mysql.sql) or
   [`schema-postgresql.sql`](audit-trail-spring-boot-starter/src/main/resources/audit-trail/schema-postgresql.sql)
   into a migration, and apply the grants at the end of the file.

3. Create a signing key with `openssl rand -base64 32`. Keep it in your secret store, never in the database or in Git.

   ```yaml
   audit-trail:
     active-key: k1
     keys:
       k1: ${AUDIT_KEY_K1}
   ```

   To rotate, add `k2` and make it active. **Keep `k1`**: it verifies the old rows.

4. Say who is acting.

   ```java
   @Bean
   ActorResolver actorResolver() {
       return () -> {
           Authentication user = SecurityContextHolder.getContext().getAuthentication();
           return user == null ? null : Actor.operationsUser(user.getName());
       };
   }
   ```

   Jobs, consumers and webhooks name themselves:
   `AuditScope.runAs(Actor.systemJob("emi-sweeper"), () -> service.markOverdue(loanId));`

5. For before and after values, supply the state of each entity type. Return a small DTO, not the JPA entity.

   ```java
   @Component
   class LoanAuditSource implements AuditSource {
       public String entityType() { return "LOAN"; }
       public Object snapshot(String id) {
           return loans.findById(id).map(l -> new Snapshot(l.getLimit(), l.getMobile())).orElse(null);
       }
       record Snapshot(BigDecimal creditLimit, @AuditMasked String mobile) {}
   }
   ```

   `@AuditMasked` stores a fingerprint, so the trail shows *that* the mobile number changed but not the number.

## Beyond the annotation

```java
auditTrail.record(new AuditEvent("REFUND_APPROVED", "PAYMENT", id, reason, before, after)); // in your transaction
auditTrail.recordSeparately(AuditEvent.of("PAN_VIEWED", "CUSTOMER", id, reason));           // its own transaction
auditTrail.history("LOAN", id, Long.MAX_VALUE, 50);                                         // newest first
auditVerifier.verifyAll(problem -> alert(problem));                                         // a nightly job, off-peak
```

Use `recordSeparately` for refused attempts and for staff reading sensitive data: those must stay recorded even when the
request fails.

## How it works

```mermaid
flowchart LR
  A[before snapshot] --> B[your method] --> C[after snapshot] --> D[lock this entity's chain] --> E[insert signed row] --> F[commit all together]
```

- **No audit, no change.** If the row cannot be written, or nobody knows who is acting, the change rolls back.
- **Each entity has its own chain.** A row's HMAC covers its content and the previous row's hash.
- **Unprotected methods stop startup** (private, final or not proxied). A missing `@Transactional` fails the first call,
  before your method runs.

## Limits: read before relying on it

- **Detects, does not prevent.** The database grants are what prevent changes.
- **Two things leave no trace in the database:** removing an entity's *entire* history from both tables, and restoring an
  older copy of both. To catch these, copy `audit_chain` daily to storage the database administrators cannot change,
  and compare.
- **Anyone with the signing key can forge rows.** Limit who can read it.
- **Changes made elsewhere are not seen:** SQL scripts, bulk updates, or calls to a method from inside its own class.
- **Changes to one entity take turns** until commit. That is fine for a loan, but do not audit thousands of updates a
  second under one ID, such as a pool account.
- **Several entities in one transaction** can deadlock if other code changes them in the opposite order. Keep one order.
- **`action`, `reason` and IDs are stored as given.** Keep PAN, mobile numbers and other personal data out of them.
- **The trail only grows.** Ask compliance for the retention period, and plan archiving. Deleting old rows breaks their chain.
- It replaces neither the ledger nor the order status history.

## Try it

```bash
mvn clean install
java -jar audit-trail-sample/target/audit-trail-sample-0.2.0-SNAPSHOT.jar

curl -X PUT localhost:8080/loans/L-1/limit -H 'Content-Type: application/json' -H 'X-Ops-User: ops-7' \
  -d '{"limit":75000,"reason":"salary revised"}'
curl localhost:8080/loans/L-1/history
```

The tests run on H2, and on MySQL 8 and PostgreSQL 16 when Docker is available. The sample uses JPA.
