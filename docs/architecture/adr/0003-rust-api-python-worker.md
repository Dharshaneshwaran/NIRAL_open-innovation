# ADR 0003 — Rust API and Python worker

- **Status:** Accepted (2026-12-03)

## Context

The team wants Rust for the backend. Content processing depends on tools that exist
mainly in Python: yt-dlp, faster-whisper, trafilatura, UMAP, HDBSCAN, fastembed.

## Decision

- **Rust (Axum)** serves all public traffic: REST, SSE, MCP, auth, team checks, search
  queries.
- **Python** runs the ingestion worker, the map job, and an internal `/internal/embed`
  endpoint.
- The two communicate only through Neon (job queue on `items.status`, `events` table), the
  internal embed endpoint, and Qdrant (the worker writes points, the API only reads them;
  ADR 0007).
- **Only Python computes embeddings**, including query embeddings for search, so the same
  model and preprocessing are always used.

## Consequences

- Positive: each language does what it is best at; the public API is fast and typed.
- Negative: two services to run and deploy; an extra network hop for query embeddings
  (small at this scale).
- If the Rust MCP SDK blocks progress, the MCP server may move to Python without changing
  tool names or outputs (06 §1).
