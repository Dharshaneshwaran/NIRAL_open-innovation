# ADR 0007 — Qdrant as the vector database (Neon keeps the app data)

- **Status:** Accepted (2026-12-03). Amends ADR 0002.
- **Research date:** 2026-12-03. Sources are listed at the end; vendor claims are marked.

## Context

HyperMind's core feature is semantic search over the team's saved content: text chunks
(transcripts, docs sections, skills, OCR), images and video frames, and one vector per item
for the map and "similar items". ADR 0002 put the vectors in Neon with pgvector. The team
decided that the vector store is the centre of the product and asked for a dedicated vector
database, researched rather than assumed.

Options compared:

| | Neon + pgvector 0.8.7 | Qdrant (Cloud or self-hosted) |
|---|---|---|
| Vector search | HNSW; up to 2,000 dims for `vector` | HNSW |
| Filtered search | Filter is applied *after* the index scan; with default `hnsw.ef_search = 40` and a filter matching 10 % of rows, about 4 rows come back. Fixed by iterative index scans (0.8.0+) | Filterable HNSW: extra graph edges per indexed payload field, plus ACORN (v1.16+) for combined strict filters |
| Team isolation | `WHERE team_id = ...` | Recommended pattern: one collection, keyword payload index with `is_tenant: true` (v1.11+) |
| Keyword search | Postgres full-text (`tsvector`) | BM25 scoring on a full-text payload index (v1.20+), usable as a prefetch in a hybrid query |
| Hybrid fusion | Written by hand in SQL (RRF) | Built in: `prefetch` + `fusion: rrf` or `dbsf`; RRF `k` configurable (v1.16+), weighted RRF (v1.17+) |
| Several vectors per record | One column per vector | Named vectors of different sizes on one point |
| Transactions with app data | Yes, same database | No; a second system to keep in sync |
| Managed free tier | Neon free plan | 1 node, 0.5 vCPU, 1 GB RAM, 4 GB disk, "about 1M vectors of 768 dimensions"; suspended after 1 week unused, deleted after 4 weeks; manual snapshots only |
| Clients | sqlx (Rust), psycopg (Python) | Official `qdrant-client` for Rust 1.20.0 and Python 1.20.0 |
| Licence | PostgreSQL licence | Apache-2.0 (server v1.20.3, released 2026-12-01) |

pgvector would also work at our scale; its filtered-search weakness is fixed by iterative
scans. Qdrant is chosen because vector search is the product's centre, and Qdrant offers
these as documented built-in features that we would otherwise hand-write: filter-aware
HNSW, tenant indexing, BM25 + dense fusion in one query, and named vectors. We also
avoid tying search quality to Postgres tuning (`ef_search`, iterative scan settings) on a
serverless database.

## Decision

1. **Neon Postgres** stays the system of record: teams, members, items, chunk text,
   images metadata, collections, events, tokens, job queue. Neon Auth and object storage
   are unchanged (ADR 0002). **pgvector is not used.**
2. **Qdrant** stores every vector and the text needed for BM25. Three collections
   (03-data-model.md section 4): `chunks`, `images`, `items`.
3. **Postgres holds all text, Qdrant can be rebuilt.** Every Qdrant point can be
   regenerated from Postgres rows plus the embedding models (`tools/reindex`). This
   protects us against the free tier's deletion rule and against model changes.
4. **One collection per kind, multitenant by `team_id`**, with the tenant index and all
   filter-field indexes created *before* any data is written (Qdrant docs: the
   filter-aware HNSW edges are only built for indexes that exist at build time; Qdrant
   Cloud's strict mode rejects filters on unindexed fields).
5. **Least privilege:** the worker uses a Qdrant API key with write access; the Rust API
   uses a read-only key. Both keys are collection-scoped and have an expiry (Qdrant Cloud
   database API keys support read-only vs manage/write, per-collection scope, and default
   to a 90-day expiry).
6. Hosting: Qdrant Cloud free cluster for the hackathon [OPEN D22: region and owner].
   Self-hosting the same version in Docker is the fallback; client code does not change.

## Consequences

- Positive: purpose-built vector search with documented filtering, tenancy and hybrid
  features; search is one Qdrant query plus one Postgres lookup by id.
- Negative: two stores. The worker writes Postgres first, then Qdrant, then marks the
  item `ready`; deletes and reprocessing must also remove Qdrant points (05 section 1).
  The `team_id` filter must be enforced in both stores (12 section 2).
- Negative: free-tier cluster is suspended after a week without use and deleted after
  four weeks. Mitigation: decision 3, plus a manual snapshot before the demo.
- Must verify on the real cluster (15-open-decisions V24–V27): server version is
  ≥ 1.20 (needed for BM25 scoring on the full-text index), strict-mode behaviour, key
  permissions, and query latency from the API host.

## Sources (read 2026-12-03)

- Qdrant docs: Multitenancy, Indexing (filterable HNSW, ACORN, BM25 scoring "Available as
  of v1.20.0"), Hybrid Queries (RRF, DBSF, `k` v1.16, weighted RRF v1.17), Vectors (named
  vectors), Points (u64 or UUID ids), Collections (cosine normalises vectors on upload),
  Cloud "Create a Cluster" (free tier limits), Cloud "Authentication" (database API keys).
  qdrant.tech/documentation, Markdown versions.
- Qdrant pricing page: free tier "0.5 vCPU / 1GB RAM / 4 GB Disk", free Cloud Inference for
  selected models.
- GitHub `qdrant/qdrant` releases (v1.20.3, 2026-12-01, Apache-2.0); crates.io
  `qdrant-client` 1.20.0; PyPI `qdrant-client` 1.20.0.
- pgvector README (filtering, iterative index scans since 0.8.0, dimension limits).
- "About 1M vectors of 768 dimensions" on the free tier is Qdrant's own figure (vendor
  claim, not tested).
