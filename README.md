# Library Hub

[![Build](https://github.com/Nitesh123-Nits/library-hub/actions/workflows/build.yml/badge.svg)](https://github.com/Nitesh123-Nits/library-hub/actions/workflows/build.yml)

Reusable Java and Spring Boot libraries for backend services. Each top-level folder is one independent Maven project
with its own version, tests and README.

| Library | What it does | Needs |
|---|---|---|
| [pii-shield](pii-shield) | Masks PAN, Aadhaar, mobile, account numbers and secrets in logs and API responses | Java 17+, Spring Boot 3.x |
| [idempotency-starter](idempotency-starter) | `@Idempotent` for controllers: a retried or double-clicked request runs once and gets the same response | Java 17+, Spring Boot 3.x, MySQL or PostgreSQL |
| [audit-trail](audit-trail) | `@Audited` for services: who changed what, before and after, in the same transaction, with tamper detection | Java 17+, Spring Boot 3.x, MySQL or PostgreSQL |
| [outbox-starter](outbox-starter) | Transactional outbox and inbox: Kafka events are never lost, and each is handled once | Java 17+, Spring Boot 3.x, Kafka, MySQL or PostgreSQL |
| [unique-id](unique-id) | Unique IDs in the length you need, 4 to 128 characters; refuses lengths that are not safe | Java 17+; Spring Boot 3.x optional |
| [transaction-guard](transaction-guard) | Fails your tests, and warns in production, when code calls another system while holding a database connection | Java 17+, Spring Boot 3.x |
| [migration-guard](migration-guard) | Fails the build when a MySQL migration would lock a large table or break a rolling deployment | Java 17+, MySQL 8 |
| [observability-starter](observability-starter) | One trace ID on every log line across services, traces, and metrics, from one dependency ([guide](observability-starter/GUIDE.md)) | Java 17+, Spring Boot 3.5 |

## Try PII Shield in two minutes

Download `pii-shield-playground.jar` from the latest PII Shield [release](https://github.com/Nitesh123-Nits/library-hub/releases)
that has it, run `java -jar pii-shield-playground.jar`, and open http://localhost:8080.
Details are in the [playground guide](pii-shield/pii-shield-sample/README.md).

## Use a library

Libraries are published to GitHub Packages, which needs a token even for public packages.

1. Create a GitHub personal access token (classic) with only `read:packages`, and add it to `~/.m2/settings.xml`:

   ```xml
   <servers>
     <server>
       <id>library-hub</id>
       <username>YOUR_GITHUB_USERNAME</username>
       <password>${env.GITHUB_PACKAGES_TOKEN}</password>
     </server>
   </servers>
   ```

2. Add the repository and the library to your service's `pom.xml`:

   ```xml
   <repositories>
     <repository>
       <id>library-hub</id>
       <url>https://maven.pkg.github.com/nitesh123-nits/library-hub</url>
     </repository>
   </repositories>

   <dependency>
     <groupId>io.github.nitesh123-nits</groupId>
     <artifactId>pii-shield-spring-boot-starter</artifactId>
     <version>0.2.0</version>
   </dependency>
   ```

Without a token, build it locally: `cd pii-shield && mvn clean install`, then use version `0.2.0-SNAPSHOT`.

## Add a library

1. Create a top-level folder with a `pom.xml` and a README. CI finds it by itself.
2. Add a row to the table above.
3. Release with a tag named `<folder>-v<version>`:

   ```bash
   git tag pii-shield-v0.2.0 && git push origin pii-shield-v0.2.0
   ```

## Releasing

See [RELEASING.md](RELEASING.md).

## Licence

Copyright 2026 Nitesh Kumar Sah. [Apache License 2.0](LICENSE). You may use, change and share these libraries, also in commercial software.
