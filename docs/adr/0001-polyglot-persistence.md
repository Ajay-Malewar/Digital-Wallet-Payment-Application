# ADR 0001: Polyglot persistence

Status: accepted

## Decision
- PostgreSQL stores the ledger, transactions and outbox (ACID, row locking, JSONB).
- MySQL stores users and KYC (general relational account data).
- Qdrant (Rust) will store embeddings for the RAG assistant (added in Phase 6).
- Redis will hold rate-limit counters, idempotency keys and chat memory.

## Why
Each store is chosen for the workload it handles best. Services own their data and never read another service's database; they communicate through REST and Kafka events.

## Consequences
No cross-database foreign keys (wallets.user_id is a plain value). Consistency between services is handled with events and the outbox pattern.
