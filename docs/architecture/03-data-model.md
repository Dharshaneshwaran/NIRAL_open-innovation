# 03 — Data Model (Neon Postgres + pgvector)

This is the target schema. Migrations live in `db/migrations/` and are applied in order.
All tables carry `team_id`; every query from the API MUST filter by the caller's team.

## 1. Entity overview

```
teams ──< members           (user ids come from Neon Auth)
teams ──< invites
teams ──< items ──< chunks  (text pieces with 384-d vectors + full-text index)
              └──< images   (originals, frames, thumbnails with 512-d CLIP vectors)
teams ──< uploads           (files waiting to become items)
teams ──< collections >──< items
teams ──< clusters          (map groups)    items.cluster_id → clusters
teams ──< events            (worker → API → SSE)
teams ──< api_tokens        (MCP access)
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
CREATE EXTENSION IF NOT EXISTS vector;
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
  embedding          vector(384),                -- item-level text vector (map + item search)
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
  end_ms      int,
  embedding   vector(384) NOT NULL,
  tsv         tsvector GENERATED ALWAYS AS
                (to_tsvector('simple', coalesce(heading,'') || ' ' || content)) STORED
);
CREATE INDEX chunks_item_idx ON chunks(item_id, ord);
CREATE INDEX chunks_team_idx ON chunks(team_id);
CREATE INDEX chunks_embedding_idx ON chunks USING hnsw (embedding vector_cosine_ops);
CREATE INDEX chunks_tsv_idx ON chunks USING gin(tsv);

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
  description  text,                         -- LLM vision description, if configured
  embedding    vector(512)                   -- CLIP image vector (NULL for thumbnails)
);
CREATE INDEX images_item_idx ON images(item_id);
CREATE INDEX images_embedding_idx ON images USING hnsw (embedding vector_cosine_ops);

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
```

## 4. Vectors

| Column | Dimensions | Model | Used for |
|--------|-----------|-------|----------|
| `chunks.embedding` | 384 | `BAAI/bge-small-en-v1.5` via fastembed [VERIFY] | Text search, MCP retrieval |
| `items.embedding` | 384 | Same model, embedding of the item's *map document* (title + summary + note + first ~1,000 characters of extracted text, or OCR/description for images) | Map layout, "similar items" |
| `images.embedding` | 512 | CLIP ViT-B/32 image encoder via fastembed [VERIFY] | Text→image and image→image search |

Rules:
- Vectors are L2-normalised before storage; cosine distance (`<=>`) is used everywhere.
- Changing an embedding model requires re-embedding all rows. The model name is stored in
  `map_runs.params` and in an app setting table if added later.
- The CLIP text encoder (512-d) is used only at query time to search `images.embedding`.

## 5. Hybrid search query (reference implementation)

Inputs: `$1` team id, `$2` query text vector (384), `$3` query text, `$4` type filter
(`item_type[]` or NULL), `$5` limit.

```sql
WITH vec AS (
  SELECT c.item_id, c.id AS chunk_id,
         row_number() OVER (ORDER BY c.embedding <=> $2) AS rnk
  FROM chunks c JOIN items i ON i.id = c.item_id
  WHERE c.team_id = $1 AND i.status = 'ready'
    AND ($4::item_type[] IS NULL OR i.type = ANY($4))
  ORDER BY c.embedding <=> $2
  LIMIT 50
),
kw AS (
  SELECT c.item_id, c.id AS chunk_id,
         row_number() OVER (ORDER BY ts_rank_cd(c.tsv, q) DESC) AS rnk
  FROM chunks c JOIN items i ON i.id = c.item_id,
       websearch_to_tsquery('simple', $3) q
  WHERE c.team_id = $1 AND i.status = 'ready' AND c.tsv @@ q
    AND ($4::item_type[] IS NULL OR i.type = ANY($4))
  ORDER BY ts_rank_cd(c.tsv, q) DESC
  LIMIT 50
),
fused AS (
  SELECT chunk_id, item_id, sum(1.0 / (60 + rnk)) AS score    -- Reciprocal Rank Fusion, k = 60
  FROM (SELECT * FROM vec UNION ALL SELECT * FROM kw) u
  GROUP BY chunk_id, item_id
)
SELECT DISTINCT ON (f.item_id) f.item_id, f.chunk_id, f.score
FROM fused f
ORDER BY f.item_id, f.score DESC
LIMIT $5;   -- the API re-sorts the result by score
```

Image search runs separately against `images.embedding` with the CLIP text vector, and the
API merges the two lists with the same RRF formula when `mode=all`.

Note: with HNSW and a `WHERE` filter, pgvector may return fewer rows than `LIMIT` when the
filter is selective. At hackathon scale this is acceptable; if results look thin, raise
`hnsw.ef_search` for the session [VERIFY behaviour on Neon's pgvector version].

## 6. Job queue claim (worker)

```sql
UPDATE items SET status = 'processing', locked_at = now(), attempts = attempts + 1
WHERE id = (
  SELECT id FROM items
  WHERE status = 'queued'
     OR (status = 'processing' AND locked_at < now() - interval '10 minutes')  -- stale lock
  ORDER BY created_at
  FOR UPDATE SKIP LOCKED
  LIMIT 1
)
RETURNING *;
```

Items with `attempts >= 3` are set to `failed` instead of being retried.

## 7. Data retention and deletion

- Deleting an item cascades to chunks, images and collection links. The worker deletes the
  related object storage files in a cleanup step (listed in `events` with kind
  `item.deleted`).
- No automatic expiry during the hackathon.
