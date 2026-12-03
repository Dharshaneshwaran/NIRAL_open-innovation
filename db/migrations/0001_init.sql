-- 0001_init.sql
-- Source: docs/architecture/03-data-model.md section 3 (copied verbatim).
-- Vectors are not stored here; they live in Qdrant (ADR 0007).
-- Do not edit after it is applied to a shared Neon branch; add 0002_*.sql instead.
-- Every query on these tables MUST filter by team_id (docs/architecture/12-security.md).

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
