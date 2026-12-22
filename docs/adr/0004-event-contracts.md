# ADR 0004: Event contract files

Status: accepted

## Decision
Events between services are defined by JSON files in `contracts/events/`. The producing service has a test that
serializes its event and compares it strictly with the file. Each consuming service has a test that reads the
same file. Services do not share Java classes.

## Why
Two services each keep their own copy of the event class, so a rename in one is invisible to the other until
production. A shared file turns that mistake into a failing test on both sides.

## Rules
- Events may gain fields, never lose or rename them. Consumers ignore fields they do not know.
- A breaking change needs a new file and topic version (`v2`), with both versions served for a while.
- Events carry ids, not names or contact details.