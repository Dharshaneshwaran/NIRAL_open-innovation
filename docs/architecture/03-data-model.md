# 03 — Data Model (Neon Postgres + Qdrant)

Neon Postgres is the system of record for all app data and all extracted text. Qdrant holds
every vector (ADR 0007); it can be rebuilt from Postgres at any time. Migrations live in
`db/migrations/` and are applied in order. All tables and all Qdrant points carry
`team_id`; every query from the API, SQL or Qdrant, MUST filter by the caller's team.

## 1. Entity overview

```
teams ──< members           (user ids come from Neon Auth)
teams ──< invites
teams ──< items ──< chunks  (text pieces; vectors + BM25 index live in Qdrant `chunks`)
              └──< images   (originals, frames, thumbnails; vectors in Qdrant `images`)
teams ──< uploads           (files waiting to become items)
teams ──< collections >──< items
teams ──< clusters          (map groups)    items.cluster_id → clusters
teams ──< events            (worker → API → SSE)
teams ──< api_tokens        (MCP access)
vector_indexes              (which Qdrant collection uses which embedding model)
```

## 2. Enumerations

| Enum | Values |
|------|--------|
| `item_type` | `reel`, `video`, `social_post`, `article`, `docs`, `skill`, `ui_reference`, `repo`, `document`, `page`, `unknown` |
| `item_status` | `queued`, `processing`, `ready`, `failed` |
| `extraction_status` | `full`, `partial`, `failed` |
| `source_kind` | `url`, `upload`, `text` |
| `chunk_kind` | `body`, `transcript`, `caption`, `ocr`, `doc_section`, `skill_section`, `metadata` |
| `image_role` | `original`, `frame`, `thumbnail` |

`type` is decided by the worker, not the client (the client MAY send a hint).

## 3. Schema (DDL)

```sql
CREATE EXTENSION IF NOT EXISTS pgcrypto;   -- gen_random_uuid()

CREATE TYPE item_type AS ENUM ('reel','video','social_post','article','docs','skill',
  'ui_reference','repo','document','page','unknown');
CREATE TYPE item_status AS ENUM ('queued','processing','ready','failed');
CREATE TYPE extraction_status AS ENUM ('full','partial','failed');
CREATE TYPE source_kind AS ENUM ('url','upload','text');
CREATE TYPE chunk_kind AS ENUM ('body','transcript','caption','ocr','doc_section',
  'skill_section','metadata');
CREATE TYPE image_role AS ENUM ('original','frame','thumbnail');

CREATE TABLE teams (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name        text NOT NULL,
  created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE members (
  team_id      uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  user_id      text NOT NULL,              -- Neon Auth user id (subject of the JWT)
  display_name text NOT NULL,
  role         text NOT NULL DEFAULT 'member' CHECK (role IN ('owner','member')),
  joined_at    timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (team_id, user_id)
);
CREATE INDEX members_user_idx ON members(user_id);

CREATE TABLE invites (
  code        text PRIMARY KEY,            -- random, URL-safe, ≥ 16 chars
  team_id     uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  created_by  text NOT NULL,
  expires_at  timestamptz NOT NULL,
  used_by     text,
  used_at     timestamptz
);

CREATE TABLE clusters (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id      uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  label        text NOT NULL,
  keywords     text[] NOT NULL DEFAULT '{}',
  size         int NOT NULL,
  center_x     real NOT NULL,
  center_y     real NOT NULL,
  map_run_id   uuid NOT NULL,
  created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE uploads (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id       uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  user_id       text NOT NULL,
  storage_key   text NOT NULL,
  filename      text NOT NULL,
  content_type  text NOT NULL,
  size_bytes    bigint NOT NULL CHECK (size_bytes > 0),
  completed     boolean NOT NULL DEFAULT false,
  created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE items (
  id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id            uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  saved_by           text NOT NULL,
  source_kind        source_kind NOT NULL,
  url                text,                       -- as shared
  url_normalized     text,                       -- after redirects + tracking removal
  url_hash           text,                       -- sha256(url_normalized), for de-duplication
  upload_id          uuid REFERENCES uploads(id),
  shared_text        text,                       -- text that came with the share, if any
  note               text,                       -- user's own note
  tags               text[] NOT NULL DEFAULT '{}',
  type_hint          item_type,                  -- optional, from client
  type               item_type NOT NULL DEFAULT 'unknown',
  status             item_status NOT NULL DEFAULT 'queued',
  extraction_status  extraction_status,
  error              text,                       -- last error message, user-safe
  attempts           int NOT NULL DEFAULT 0,
  locked_at          timestamptz,                -- set when a worker claims the job
  title              text,
  author             text,
  published_at       timestamptz,
  source_domain      text,
  summary            text,                       -- LLM or extractive summary
  card               jsonb,                      -- type-specific structured card (see 05)
  thumbnail_key      text,                       -- object storage key
  duration_ms        int,                        -- reels/videos
  indexed_at         timestamptz,                -- when this item's points were written to Qdrant
  map_x              real,
  map_y              real,
  cluster_id         uuid REFERENCES clusters(id) ON DELETE SET NULL,
  created_at         timestamptz NOT NULL DEFAULT now(),
  updated_at         timestamptz NOT NULL DEFAULT now(),
  processed_at       timestamptz,
  CHECK (url IS NOT NULL OR upload_id IS NOT NULL OR shared_text IS NOT NULL)
);
CREATE UNIQUE INDEX items_team_url_uniq ON items(team_id, url_hash) WHERE url_hash IS NOT NULL;
CREATE INDEX items_team_created_idx ON items(team_id, created_at DESC);
CREATE INDEX items_queue_idx ON items(status, created_at) WHERE status IN ('queued','processing');
CREATE INDEX items_team_type_idx ON items(team_id, type);
CREATE INDEX items_tags_idx ON items USING gin(tags);

CREATE TABLE chunks (
  id          bigserial PRIMARY KEY,
  item_id     uuid NOT NULL REFERENCES items(id) ON DELETE CASCADE,
  team_id     uuid NOT NULL,
  ord         int NOT NULL,                  -- order inside the item
  kind        chunk_kind NOT NULL,
  heading     text,                          -- doc/skill section heading path
  content     text NOT NULL,
  start_ms    int,                           -- transcript timestamps
  end_ms      int
);
CREATE INDEX chunks_item_idx ON chunks(item_id, ord);
CREATE INDEX chunks_team_idx ON chunks(team_id);

CREATE TABLE images (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  item_id      uuid NOT NULL REFERENCES items(id) ON DELETE CASCADE,
  team_id      uuid NOT NULL,
  role         image_role NOT NULL,
  storage_key  text NOT NULL,
  frame_ms     int,                          -- for video frames
  width        int,
  height       int,
  ocr_text     text,
  description  text                          -- LLM vision description, if configured
);
CREATE INDEX images_item_idx ON images(item_id);

CREATE TABLE collections (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id     uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  name        text NOT NULL,
  created_by  text NOT NULL,
  created_at  timestamptz NOT NULL DEFAULT now(),
  UNIQUE (team_id, name)
);
CREATE TABLE collection_items (
  collection_id uuid NOT NULL REFERENCES collections(id) ON DELETE CASCADE,
  item_id       uuid NOT NULL REFERENCES items(id) ON DELETE CASCADE,
  added_by      text NOT NULL,
  added_at      timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (collection_id, item_id)
);

CREATE TABLE map_runs (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id      uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  item_count   int NOT NULL,
  params       jsonb NOT NULL,               -- UMAP/HDBSCAN parameters used
  started_at   timestamptz NOT NULL DEFAULT now(),
  finished_at  timestamptz
);

CREATE TABLE events (
  id          bigserial PRIMARY KEY,
  team_id     uuid NOT NULL,
  kind        text NOT NULL,                 -- item.created | item.updated | item.deleted | map.updated
  item_id     uuid,
  payload     jsonb NOT NULL DEFAULT '{}',
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX events_team_id_idx ON events(team_id, id);

CREATE TABLE api_tokens (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id       uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  user_id       text NOT NULL,
  name          text NOT NULL,               -- e.g. "OpenCode on laptop"
  prefix        text NOT NULL,               -- first 8 chars, shown in UI
  token_hash    text NOT NULL UNIQUE,        -- sha256 of the full token; token shown once
  created_at    timestamptz NOT NULL DEFAULT now(),
  last_used_at  timestamptz,
  revoked_at    timestamptz
);

-- Which Qdrant collection was built with which embedding model (ADR 0008). Written by the
-- worker when it creates a collection; the API compares it with /internal/embed's models.
CREATE TABLE vector_indexes (
  collection   text PRIMARY KEY,             -- e.g. 'chunks_v1'
  vector_name  text NOT NULL,                -- named vector inside the collection, e.g. 'text'
  model        text NOT NULL,                -- e.g. 'ibm-granite/granite-embedding-small-english-r2'
  dim          int  NOT NULL CHECK (dim > 0),
  created_at   timestamptz NOT NULL DEFAULT now()
);
```

### 3.1 Later migrations

| File | Change |
|------|--------|
| `0002_retry_backoff.sql` | `items.next_attempt_at` for retry backoff (section 6) |
| `0003_mcp_calls.sql` | `mcp_calls`: team, token, user, tool, input (first 500 chars), result count, latency, ok, time (06 section 6) |

Migrations are applied with `bun --env-file=.env tools/migrate.ts` and recorded in `schema_migrations`.

## 4. Vectors (Qdrant)

All vectors live in Qdrant (ADR 0007). Models are defined in ADR 0008. Every collection
uses cosine distance. The worker L2-normalises all vectors before writing or querying.

### 4.1 Collections

Collection names carry a version suffix. A model change creates `*_v2` and re-indexes from
Postgres; the old collection is dropped afterwards.

| Collection | Point id | Named vector | Dims | Model | One point per |
|------------|----------|--------------|------|-------|---------------|
| `chunks_v1` | `chunks.id` (u64) | `text` | 384 | `ibm-granite/granite-embedding-small-english-r2` | Text chunk |
| `images_v1` | `images.id` (UUID) | `image` | 768 | `google/siglip2-base-patch16-224` (image tower) | Original image or video frame (not thumbnails) |
| `items_v1` | `items.id` (UUID) | `text` | 384 | Same text model, embedding of the item's *map document* (10 section 1) | Ready item |

Qdrant allows point ids that are unsigned 64-bit integers or UUIDs, so each point id is
the Postgres primary key of its row. A point can always be traced back to Postgres, and
re-upserting the same row overwrites the old point.

### 4.2 Payload (stored on every point)

| Field | Type | Payload index | Collections | Purpose |
|-------|------|---------------|-------------|---------|
| `team_id` | UUID string | `keyword`, `is_tenant: true` | all | Team isolation (required filter on every query) |
| `item_id` | UUID string | `keyword` | all | Group results per item; delete all points of an item |
| `item_type` | string (`item_type` enum value) | `keyword` | all | `types` filter |
| `saved_by` | string (user id) | `keyword` | all | `saved_by` filter |
| `created_ts` | integer, item `created_at` in Unix seconds | `integer` (range) | all | `since` filter |
| `kind` | string (`chunk_kind` / `image_role`) | `keyword` | chunks, images | `find_skill` uses `skill_section`, `find_docs` uses `doc_section` |
| `text` | string, `heading + "\n" + content` | `text` (tokenizer `word`, lowercase, **`scoring: bm25`**) | chunks | BM25 keyword search (Qdrant ≥ 1.20) |
| `start_ms` | integer or absent | none | chunks | Returned to show video timestamps |
| `frame_ms` | integer or absent | none | images | Returned to show the frame time |

Rules:
- The worker creates each collection and **all payload indexes above before writing any
  point** (Qdrant: filter-aware HNSW edges are built only for indexes that exist; Qdrant
  Cloud strict mode rejects filters on unindexed fields). Creation is idempotent and
  records the collection in `vector_indexes`.
- Only items with status `ready` have points. The worker writes Postgres rows first, then
  Qdrant points, then sets `items.indexed_at` and `status = 'ready'`.
- Reprocessing an item deletes its points first (filter `item_id`), then writes new ones.
- Deleting an item: Postgres cascades; the worker's cleanup step (on the `item.deleted`
  event) deletes the item's points in all three collections by `item_id` + `team_id`, and
  the object storage files.
- Stemming and stop words on the `text` index are not enabled yet [OPEN: test on real
  queries]. Qdrant applies the same settings to indexed text and to queries.

## 5. Search query (reference implementation)

Inputs: team id, query text, optional `types`, `saved_by`, `since`, limit.

1. The Rust API calls the worker `POST /internal/embed` with the query and gets a 384-d
   text vector (granite) and, for `mode` `all` or `image`, a 768-d SigLIP 2 text vector.
2. The API builds one filter used for every Qdrant call:
   `must: [team_id = <team>, item_type in types?, saved_by = ?, created_ts >= since?]`.
3. **Text search** (`mode` `all` or `text`): one Query API call on `chunks_v1`:

   ```json
   {
     "prefetch": [
       { "query": [/* 384 floats */], "using": "text", "filter": { "...": "team filter" }, "limit": 50 },
       { "query": { "text": "<query text>" }, "using": "text", "filter": { "...": "team filter" }, "limit": 50 }
     ],
     "query": { "fusion": "rrf" },
     "filter": { "...": "team filter" },
     "limit": 100,
     "with_payload": ["item_id", "kind", "start_ms"]
   }
   ```

   The first prefetch is dense vector search; the second is BM25 on the `text` payload
   index: the query is a text query and the payload field name goes in `using` (verified
   with Python `qdrant-client` 1.20.0 on 2026-12-03 as
   `Prefetch(query=TextQuery(text=q), using="text")`, V25).
4. **Image search** (`mode` `all` or `image`): nearest neighbours on `images_v1` with the
   SigLIP 2 text vector, same filter, limit 50.
5. The API keeps the best-scoring point per `item_id`, merges the text and image lists
   with RRF (`k = 60`) when `mode=all`, and takes the top `limit` items.
6. The API loads those items and the matching chunk text from Postgres with
   `WHERE team_id = $team AND id = ANY($ids)`, and returns them in score order.

Qdrant's RRF uses the same formula `sum(1 / (k + rank))`; `k` is configurable as of
v1.16 and per-prefetch weights as of v1.17 [OPEN: tune only if results look unbalanced].

"Similar items" (`GET /v1/items/{id}/similar`) is a nearest-neighbour query on
`items_v1` using the item's own vector, with the team filter, excluding the item itself.

## 6. Job queue claim (worker)

```sql
UPDATE items SET status = 'processing', locked_at = now(), attempts = attempts + 1
WHERE id = (
  SELECT id FROM items
  WHERE (status = 'queued' AND (next_attempt_at IS NULL OR next_attempt_at <= now()))  -- 0002
     OR (status = 'processing' AND locked_at < now() - interval '10 minutes')  -- stale lock
  ORDER BY created_at
  FOR UPDATE SKIP LOCKED
  LIMIT 1
)
RETURNING *;
```

Items with `attempts >= 3` are set to `failed` instead of being retried. A failed attempt below
that sets `status = 'queued'` and `next_attempt_at = now() + 30 s` (after attempt 1) or `+ 2 min`
(after attempt 2) (migration `0002_retry_backoff.sql`). The claim is the one query that reads
across teams; every later query for the claimed item uses its `team_id`.

## 7. Data retention and deletion

- Deleting an item cascades to chunks, images and collection links. The worker deletes the
  item's Qdrant points and the related object storage files in a cleanup step (listed in
  `events` with kind `item.deleted`).
- No automatic expiry during the hackathon.
