# ADR 0002: Transactional outbox for domain events

Status: accepted

## Decision
A transfer saves a TransferCompleted event in the `outbox_events` table in the same database transaction as the
money movement. A relay inside the wallet service publishes unsent rows to Kafka and marks them published.

## Why
Publishing to Kafka directly after the commit can fail between the two steps, so money moves and nobody is
told (or the reverse). A database transaction cannot include Kafka. The outbox keeps both in one atomic write.

## Consequences
- Delivery is at least once. Consumers must ignore duplicates (by transaction id).
- Transfers never depend on Kafka being available.
- The relay locks rows with FOR UPDATE SKIP LOCKED, so several instances can run safely.
- Published rows accumulate and need a retention job later.
- Events carry user ids only, no names or contact data.