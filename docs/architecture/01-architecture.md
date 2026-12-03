# 01 — Architecture

## 1. Component diagram

```
┌──────────────┐ ┌──────────────┐ ┌──────────────┐          ┌───────────────────┐
│  iOS app     │ │ Android app  │ │  Web app     │          │ OpenCode / Kiro   │
│  SwiftUI     │ │ Compose      │ │ React + Vite │          │ (developer laptop)│
│  + Share Ext │ │ + share      │ │ + deck.gl    │          └─────────┬─────────┘
└──────┬───────┘ └──────┬───────┘ └──────┬───────┘                    │ MCP
       │  HTTPS (JSON, SSE), Bearer JWT  │                            │ Streamable HTTP
       └────────────────┼────────────────┘                            │ Bearer token
                        ▼                                             ▼
             ┌─────────────────────────────────────────────────────────────┐
             │                 RUST API  (services/api)                    │
             │  Axum: /v1/* REST · /v1/events SSE · /mcp (rmcp)            │
             │  auth (Neon Auth JWT, MCP tokens) · team checks · search    │
             └───────┬──────────────────────────────┬──────────────────────┘
                     │ SQL (sqlx)                   │ HTTP (private)
                     ▼                              ▼  POST /internal/embed
             ┌──────────────────┐        ┌───────────────────────────────┐
             │      NEON        │◄───────│   PYTHON WORKER               │
             │ Postgres+pgvector│  SQL   │  (services/worker)            │
             │ Neon Auth        │        │  job loop: classify → extract │
             │ Object storage   │◄───────│  → embed → store              │
             └──────────────────┘ files  │  map job: UMAP + HDBSCAN      │
                                         │  embed server (internal only) │
                                         └───────────────────────────────┘
```

## 2. Components and responsibilities

| Component | Responsibilities | Does NOT do |
|-----------|------------------|-------------|
| iOS app | Login, Share Extension, library, item page, search, collections | Talk to the database directly; process content |
| Android app | Same as iOS, share intent instead of extension | Same as iOS |
| Web app | Login, paste/upload to save, library, search, full map visualizer, MCP token management | Same as iOS |
| Rust API | Authenticate every request; enforce team isolation; create items; serve library, search, map; SSE events; MCP server; upload signing | Download, transcribe or embed content |
| Python worker | Claim queued jobs; classify; extract; chunk; embed; write results; compute map layout and clusters; serve `/internal/embed` for query embeddings | Serve public traffic; check user auth |
| Neon | Postgres + pgvector storage; Neon Auth user accounts; object storage for images/frames/files | Business logic |

**Rule:** clients only ever talk to the Rust API. Only the Rust API and the Python worker
hold database credentials.

## 3. Main flows

### 3.1 Save a link from a phone

```
User taps Share → HyperMind
  → app sends POST /v1/items {url, shared_text?, note?}  (Bearer JWT)
  → Rust API: verify JWT, check team, normalise URL, de-duplicate by url_hash
  → INSERT items (status='queued') → return 202 {item}
  → SSE event item.created to all team members
Python worker (polling loop)
  → claims item (FOR UPDATE SKIP LOCKED), status='processing'
  → classify → extract → chunk → embed → store chunks/images
  → status='ready' (or 'failed'), extraction_status = full | partial | failed
  → INSERT INTO events → Rust API relays item.updated over SSE
```

### 3.2 Save an image, PDF or skill file

```
App requests POST /v1/uploads {filename, content_type, size}
  → Rust API returns {upload_id, upload_url} (pre-signed, short expiry)  [VERIFY Neon object storage API]
App uploads the bytes directly to object storage
App calls POST /v1/items {upload_id, note?}
  → same queue flow as 3.1
```

### 3.3 Search

```
Client GET /v1/search?q=...&types=...
  → Rust API calls worker POST /internal/embed {texts:[q]} → text vector (+ CLIP text vector)
  → one SQL query: vector similarity + full-text rank, fused with Reciprocal Rank Fusion
  → filtered by team_id and optional type/member/date
  → returns items with the matching snippet and (for video) timestamp
```

### 3.4 AI tool grounding

```
Developer asks OpenCode: "set up Next.js and build a coming-soon page"
  → rule file tells the agent to call MCP tool ground(task) first
  → Rust API /mcp: ground → runs find_skill + find_docs + find_references
  → returns a brief: skill text, doc sections, references, each with source URL + item id
  → agent writes code from the brief and lists the sources used
```

### 3.5 Map refresh

```
Worker map job runs when ≥ N new ready items since last run, or every M minutes [OPEN: N, M]
  → load item-level vectors for the team → UMAP to 2D → HDBSCAN clusters
  → name clusters (keywords; LLM name if a provider is configured)
  → write items.map_x/map_y/cluster_id and clusters table → event map.updated
```

## 4. Communication between Rust API and Python worker

| Channel | Direction | Purpose |
|---------|-----------|---------|
| `items.status` column | API → worker | Job queue (`queued` → `processing` → `ready` / `failed`) |
| `events` table | worker → API | Worker writes an event row; API polls it (every 1 s) and relays over SSE |
| `POST /internal/embed` | API → worker | Embed search queries with exactly the same models used at ingestion |

No message broker is used. Reason: fewer moving parts in 15 hours; Postgres row locking
is enough at team scale. Postgres `LISTEN/NOTIFY` is not relied on because Neon's pooled
connections may not support it [VERIFY]; polling works with any connection.

## 5. Deployment

| Environment | Rust API | Python worker | Database |
|-------------|----------|---------------|----------|
| Local dev | `bazel run //services/api` on laptop | `bazel run //services/worker` on laptop | Neon dev branch |
| Hackathon demo | [OPEN] cloud host or laptop + tunnel | Same host as API (private network) | Neon main branch |

Options for the demo host are listed in 15-open-decisions.md. Phones on mobile data need a
public HTTPS URL, so a laptop deployment requires a tunnel.

Neon branching: each developer MAY use their own Neon branch for schema experiments;
the shared demo data lives on `main`.

## 6. Non-functional targets (hackathon scale)

| Property | Target |
|----------|--------|
| Team size | 4 users, up to ~5,000 items |
| Save request latency (API returns 202) | < 500 ms |
| Article ready | < 15 s |
| 60-second reel ready (CPU transcription) | < 90 s [VERIFY on demo host] |
| Search latency | < 800 ms including query embedding |
| Map refresh | < 30 s for 5,000 items |
