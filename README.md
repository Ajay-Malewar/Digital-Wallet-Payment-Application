# Digital Wallet & Payments Platform

Java 21, Spring Boot 4.2, microservices with an API gateway, PostgreSQL, MySQL, Kafka, Redis and Qdrant. An AI support assistant (Spring AI + RAG) is added in a later phase.

## Status
Phases 1-5 complete: accounts and JWT, wallets and double-entry ledger, event-driven notifications, API gateway with rate limiting. Next: Phase 6, AI assistant.

## Services
| Service | Port | Data store |
|---|---|---|
| api-gateway | 8084 | Redis (rate limit counters) |
| user-service | 8081 | MySQL `wallet_users` |
| wallet-service | 8082 | PostgreSQL `wallet_ledger` |
| notification-service | 8083 | PostgreSQL `wallet_notifications` |

Clients call the user and wallet APIs through the gateway at `http://localhost:8084`. It limits `/api/**` to 60 requests per minute per client IP.

## Run locally
1. Copy the env file and edit the passwords: `cp .env.example .env`
2. Start the infrastructure: `docker compose up -d`
3. Start each service in its own terminal: `mvn -pl <service> spring-boot:run`
   (`user-service`, `wallet-service`, `notification-service`, `api-gateway`)
4. Check everything end to end: `.\scripts\smoke-test.ps1`
5. API requests: import `docs/postman/Wallet-Platform.postman_collection.json` and use **Run collection**.

The default DB passwords in `application.yml` match `.env.example`. If you change them, set `USER_DB_PASSWORD`, `WALLET_DB_PASSWORD` or `NOTIFICATION_DB_PASSWORD` in that service's terminal.

## Tests
`mvn -B verify` (needs Docker for Testcontainers)

## Structure
```
wallet-platform/
  pom.xml                 parent POM (Java 21, Spring Boot 4.2)
  docker-compose.yml      local infrastructure
  api-gateway/            routing and rate limiting
  user-service/           accounts, login, JWT (MySQL)
  wallet-service/         wallets, ledger, transfers (PostgreSQL)
  notification-service/   Kafka consumer, notifications (PostgreSQL)
  contracts/              event contracts
  scripts/                smoke test
  docs/                   ADRs, database schema, Postman collection
  .github/workflows/      CI
```