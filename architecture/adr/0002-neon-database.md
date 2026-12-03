# ADR 0002 — Neon (Postgres + pgvector) as the only database

- **Status:** Accepted (2026-12-03)

## Context

HyperMind needs relational data (teams, items, collections), full-text search and vector
search, shared by 4 users. Options considered: Supabase (Postgres + Auth + Storage +
Realtime), a dedicated vector database (Qdrant, Chroma) next to a relational database, and
Neon.

## Decision

Use Neon Postgres with the `pgvector` extension for all data, Neon Auth for accounts, and
Neon object storage for files (fallback: any S3-compatible store such as Cloudflare R2).

## Consequences

- Positive: one database for relational, full-text and vector queries — hybrid search is a
  single SQL query; Neon branches allow per-developer schema experiments.
- Negative compared with Supabase: no built-in realtime and no direct client access —
  the Rust API provides SSE and all access control. Neon Auth's native-app sign-in flow
  and object storage details must be verified (15-open-decisions V2–V4).
- A dedicated vector database is unnecessary at team scale (≤ ~5,000 items).
