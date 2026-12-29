# Digital Wallet & Payments Platform

A full-stack digital wallet: Java 21 and Spring Boot 4.2 microservices with a React frontend, a double-entry ledger, event-driven notifications, an API gateway and a local AI support assistant.

## Architecture
```mermaid
flowchart LR
    C[React app :5173] --> G[api-gateway :8084]
    G --> R[(Redis)]
    G --> U[user-service :8081]
    G --> W[wallet-service :8082]
    G --> A[assistant-service :8085]
    U --> M[(MySQL)]
    W --> P[(PostgreSQL ledger)]
    W -- outbox --> K[[Kafka]]
    K --> N[notification-service :8083]
    N --> PN[(PostgreSQL notifications)]
    A -- read-only, caller's JWT --> W
    A --> Q[(Qdrant)]
    A --> O[Ollama on host]
```

## Design highlights
- **Money safety:** double-entry ledger, locking and idempotency keys, so a retried request does not move money twice.
- **Reliable events:** outbox pattern, idempotent consumer, retries and dead-letter topics.
- **Contracts:** tests check the event format shared between services.
- **Security:** JWT, gateway rate limiting and a JWT secret supplied by the environment.
- **AI limits:** the assistant has read-only tools and cannot move money.

Decisions are recorded in [`docs/adr`](docs/adr).

## Setup
1. Copy the env file and edit the passwords: `cp .env.example .env`
2. Set `APP_JWT_SECRET` to a random value of 32+ characters (needed by user, wallet and assistant services).
3. For the assistant, install [Ollama](https://ollama.com/download), then run `ollama pull llama3.2:3b` and `ollama pull nomic-embed-text`.
4. Start the infrastructure: `docker compose up -d`
5. On a fresh PostgreSQL volume only:

```bash
docker exec wallet-postgres psql -U wallet_user -d wallet_ledger -c "CREATE DATABASE wallet_notifications"
```

## Run the backend
Everything in Docker (stop Maven-run services first):

```bash
docker compose --profile apps up -d --build
docker compose --profile apps down        # stop; keeps your data
```

Or run each service with Maven: `mvn -pl <service> spring-boot:run`. If you changed the DB passwords, set `USER_DB_PASSWORD`, `WALLET_DB_PASSWORD` or `NOTIFICATION_DB_PASSWORD`.

## Run the frontend
Needs Node.js 22 LTS. With the backend running:

```bash
cd wallet-ui
npm install
npm run dev
```

Open http://localhost:5173. You can register, log in, add money, send money, view history and ask the assistant. The dev server forwards `/api` to the gateway. A page refresh logs you out, as the token is kept only in memory.

## API documentation
| Service | Swagger UI |
|---|---|
| user-service | http://localhost:8081/swagger-ui.html |
| wallet-service | http://localhost:8082/swagger-ui.html |
| assistant-service | http://localhost:8085/swagger-ui.html |

Log in through the user page, then click **Authorize** and paste the `accessToken`. The docs pages are public, so disable them in a real deployment.

## 5-minute demo
1. Start the backend and frontend.
2. Register two users in the app and note the second user's wallet ID.
3. As the first user, add money, send some to the second wallet and show the history.
4. Ask the assistant for your balance, then ask it to send money.
5. In Postman, run the collection in `docs/postman` to show the replayed transfer (5.7) and the rate limit (folder 8).

## Tests
`mvn -B verify` (needs Docker for Testcontainers). CI runs it on pull requests. `.\scripts\smoke-test.ps1` checks the running system end to end.

## Structure
```
wallet-ui/              React frontend (Vite)
api-gateway/            routing and rate limiting
user-service/           accounts, login, JWT
wallet-service/         wallets, ledger, transfers
notification-service/   Kafka consumer, notifications
assistant-service/      AI support assistant
contracts/              event contracts
scripts/                smoke test
docs/                   ADRs, database schema, Postman collection
```