
# Digital Wallet & Payments Platform

Java 21, Spring Boot 3, microservices with PostgreSQL, MySQL, Kafka, Redis and Qdrant. An AI support assistant (Spring AI + RAG) is added in a later phase.

## Status
Phase 1 (Foundation): project structure, infrastructure, migrations, CI skeleton.

## Quick start
```bash
cp .env.example .env            # then edit the passwords
docker compose up -d            # MySQL, PostgreSQL, Redis, Kafka, Qdrant
mvn -B verify                   # build + tests (needs Docker for Testcontainers)

# run services (two terminals)
mvn -pl user-service spring-boot:run     # http://localhost:8081/actuator/health
mvn -pl wallet-service spring-boot:run   # http://localhost:8082/actuator/health
```
The default DB passwords in application.yml match .env.example; override with the USER_DB_* and WALLET_DB_* environment variables.

## Structure
```
wallet-platform/
  pom.xml                 parent POM (Java 21, Spring Boot 3.5)
  docker-compose.yml      local infrastructure
  user-service/           accounts, KYC (MySQL)
  wallet-service/         wallets, ledger, transfers (PostgreSQL)
  docs/adr/               architecture decision records
  .github/workflows/      CI
```

## Run everything locally
| Service | Port | Database |
|---|---|---|
| user-service | 8081 | MySQL `wallet_users` |
| wallet-service | 8082 | PostgreSQL `wallet_ledger` |
| notification-service | 8083 | PostgreSQL `wallet_notifications` |

1. `docker compose up -d`
2. Start each service in its own terminal with its database password set
   (`USER_DB_PASSWORD`, `WALLET_DB_PASSWORD`, `NOTIFICATION_DB_PASSWORD`):
   `mvn -pl <service> spring-boot:run`
3. Check everything works end to end: `.\scripts\smoke-test.ps1`
4. API requests: import `docs/postman/Wallet-Platform.postman_collection.json`.

Tests: `mvn -B verify` (needs Docker for Testcontainers).



# Digital-Wallet-Payment-Application

