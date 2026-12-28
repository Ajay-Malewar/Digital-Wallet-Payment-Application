# Digital Wallet & Payments Platform

Java 21, Spring Boot 4.2, microservices with an API gateway, PostgreSQL, MySQL, Kafka, Redis and Qdrant, plus a local AI support assistant (Spring AI + Ollama + RAG).

## Status
Phases 1-6 complete: accounts and JWT, wallets and double-entry ledger, event-driven notifications, API gateway with rate limiting, AI assistant. All services can also run in Docker Compose.

## Services
| Service | Port | Data store |
|---|---|---|
| api-gateway | 8084 | Redis (rate limit counters) |
| user-service | 8081 | MySQL `wallet_users` |
| wallet-service | 8082 | PostgreSQL `wallet_ledger` |
| notification-service | 8083 | PostgreSQL `wallet_notifications` |
| assistant-service | 8085 | Qdrant (FAQ vectors) |

Clients call the user, wallet and assistant APIs through the gateway at `http://localhost:8084`. It limits `/api/**` to 60 requests per minute per client IP.

## Setup
1. Copy the env file and edit the passwords: `cp .env.example .env`
2. Set `APP_JWT_SECRET` to a random value of 32+ characters. user-service, wallet-service and assistant-service need the same value and will not start without it.
3. For the assistant, install [Ollama](https://ollama.com/download) on the host and pull the models:

```bash
ollama pull llama3.2:3b
ollama pull nomic-embed-text
```

The `wallet_notifications` database is not created by `POSTGRES_DB`. On a fresh PostgreSQL volume, create it once after the infrastructure is up:

```bash
docker exec wallet-postgres psql -U wallet_user -d wallet_ledger -c "CREATE DATABASE wallet_notifications"
```

## Run everything in Docker
Stop any services started with Maven first, as they use the same ports.

```bash
docker compose --profile apps up -d --build
docker compose --profile apps down        # stop; keeps your data
```

The apps can take a few minutes to start.

## Run services with Maven
1. Start the infrastructure: `docker compose up -d`
2. Start each service in its own terminal: `mvn -pl <service> spring-boot:run`
   (`user-service`, `wallet-service`, `notification-service`, `assistant-service`, `api-gateway`)

The default DB passwords in `application.yml` match `.env.example`. If you change them, set `USER_DB_PASSWORD`, `WALLET_DB_PASSWORD` or `NOTIFICATION_DB_PASSWORD` in that service's terminal.

## Check it works
- Wallet flow end to end: `.\scripts\smoke-test.ps1`
- API requests: import `docs/postman/Wallet-Platform.postman_collection.json` and use **Run collection**.

## AI assistant
`POST /api/v1/assistant/chat` with a JWT and `{"message": "What is my balance?"}`. It answers from the FAQ and can read your wallet and transactions. It cannot move money. Answers come from a small local model, so they can be wrong.

## Tests
`mvn -B verify` (needs Docker for Testcontainers)

## Structure
```
wallet-platform/
  pom.xml                 parent POM (Java 21, Spring Boot 4.2)
  Dockerfile              one image recipe for all services
  docker-compose.yml      infrastructure, plus apps under the "apps" profile
  api-gateway/            routing and rate limiting
  user-service/           accounts, login, JWT (MySQL)
  wallet-service/         wallets, ledger, transfers (PostgreSQL)
  notification-service/   Kafka consumer, notifications (PostgreSQL)
  assistant-service/      AI support assistant
  contracts/              event contracts
  scripts/                smoke test
  docs/                   ADRs, database schema, Postman collection
  .github/workflows/      CI
```