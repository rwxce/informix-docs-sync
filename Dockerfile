# Stage 1: Build
FROM maven:3.9.9-eclipse-temurin-24 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -q clean package -DskipTests

# Stage 2: Execution
FROM eclipse-temurin:24-jdk-alpine
WORKDIR /app

COPY --from=build /build/target/informix-docs-sync-1.0-SNAPSHOT.jar /app/app.jar
COPY envs /app/envs
COPY lib /app/lib

CMD ["sh", "-c", "\
  for f in /app/envs/.env_*; do \
    if [ -f \"$f\" ] && [ \"${f##*/}\" != \".env_docker\" ]; then \
      echo \"--- Loading $f ---\"; \
      export $(grep -v '^#' $f | xargs); \
      echo \"Syncing DB: ${DB_NAME}\"; \
      java -cp /app/app.jar:/app/lib/* rmb.informixsync.Main; \
    fi; \
  done; \
  echo '=== All DBs synced, triggering webhook ==='; \
  java -cp /app/app.jar:/app/lib/* rmb.informixsync.utils.WebhookUtils" ]