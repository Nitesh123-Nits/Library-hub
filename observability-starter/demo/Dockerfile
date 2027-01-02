FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY . .
RUN mvn --batch-mode --quiet -DskipTests package

FROM eclipse-temurin:17-jre
COPY --from=build /build/observability-sample/target/observability-playground.jar /app.jar
ENTRYPOINT ["java", "-jar", "/app.jar"]
