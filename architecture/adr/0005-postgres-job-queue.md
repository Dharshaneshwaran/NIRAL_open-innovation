# ADR 0005 — Postgres table as the job queue (no message broker)

- **Status:** Accepted (2026-12-03)

## Context

Saved items must be processed asynchronously by the Python worker, and status changes must
reach clients live. Options: Redis/RabbitMQ/NATS, Postgres `LISTEN/NOTIFY`, or polling a
table with row locks.

## Decision

- Queue = `items.status` with `SELECT … FOR UPDATE SKIP LOCKED` claims, attempts counter
  and stale-lock recovery (03 §6).
- Worker → API notifications = `events` table polled by the API every second and relayed
  over SSE; clients resume with `Last-Event-ID`.
- `LISTEN/NOTIFY` is not relied on because behaviour with Neon's pooled connections is
  unverified.

## Consequences

- Positive: no extra infrastructure; queue state is visible with plain SQL; events table
  also provides replay for reconnecting clients.
- Negative: up to ~1 s delay for live updates; polling load is negligible at team scale.
- Revisit if scale grows far beyond a team.
