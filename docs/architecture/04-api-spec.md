# 04 — API Specification (Rust API)

Base URL: `https://<api-host>` [OPEN: host]. All paths are versioned under `/v1`.
The machine-readable contract is `api/openapi.yaml`; **if this document and the OpenAPI
file disagree, the OpenAPI file wins** and this document is fixed.

## 1. Conventions

| Topic | Rule |
|-------|------|
| Format | JSON, UTF-8, `snake_case` field names |
| Auth | `Authorization: Bearer <Neon Auth JWT>` for apps; `Authorization: Bearer hm_<token>` for MCP |
| Team | The caller's active team is sent as header `X-Team-Id: <uuid>`. The API checks membership on every request |
| IDs | UUID strings |
| Time | ISO 8601 UTC, e.g. `2026-12-03T10:15:00Z` |
| Pagination | Cursor based: `?limit=30&cursor=<opaque>` → response `next_cursor` (null at end). Max `limit` 100 |
| Errors | `{"error": {"code": "string", "message": "human readable", "details": {}}}` |
| Idempotency | `POST /v1/items` accepts `Idempotency-Key` header; a repeated key within 24 h returns the original response |

### Error codes

| HTTP | `code` | When |
|------|--------|------|
| 400 | `invalid_request` | Malformed body or parameters |
| 401 | `unauthenticated` | Missing/invalid/expired token |
| 403 | `forbidden` | Not a member of the team, or token revoked |
| 404 | `not_found` | Resource does not exist in this team |
| 409 | `duplicate` | Same normalised URL already saved in this team (body includes `existing_item_id`) |
| 413 | `too_large` | Upload over limit [OPEN: limit, default 25 MB] |
| 422 | `unsupported` | File type not accepted |
| 429 | `rate_limited` | Too many requests |
| 500 | `internal` | Unexpected error (no internals leaked) |

## 2. Shared objects

### Item (summary form, used in lists)

```json
{
  "id": "uuid",
  "type": "reel | video | social_post | article | docs | skill | ui_reference | repo | document | page | unknown",
  "status": "queued | processing | ready | failed",
  "extraction_status": "full | partial | failed | null",
  "title": "string | null",
  "source_domain": "instagram.com",
  "url": "string | null",
  "thumbnail_url": "signed URL | null",
  "summary": "string | null",
  "tags": ["string"],
  "saved_by": {"user_id": "string", "display_name": "string"},
  "created_at": "timestamp",
  "cluster": {"id": "uuid", "label": "string"} 
}
```

### Item (detail form) = summary form plus

```json
{
  "note": "string | null",
  "shared_text": "string | null",
  "author": "string | null",
  "published_at": "timestamp | null",
  "duration_ms": 61000,
  "card": { "kind": "recipe | tool_list | key_points | steps | design | none", "...": "type-specific" },
  "error": "string | null",
  "chunks": [ {"id": 1, "kind": "transcript", "heading": null, "content": "string", "start_ms": 0, "end_ms": 4200} ],
  "images": [ {"id": "uuid", "role": "frame", "url": "signed URL", "frame_ms": 3000, "ocr_text": "string | null", "description": "string | null"} ],
  "collections": [ {"id": "uuid", "name": "string"} ]
}
```

## 3. Endpoints

### 3.1 Account and team

| Method | Path | Body | Response |
|--------|------|------|----------|
| GET | `/v1/me` | — | `{user_id, display_name, teams:[{id,name,role}]}` |
| POST | `/v1/teams` | `{name, display_name}` | `201 {team}` — caller becomes owner |
| POST | `/v1/teams/{team_id}/invites` | `{expires_in_hours?: 72}` | `201 {code, expires_at}` |
| POST | `/v1/invites/{code}/accept` | `{display_name}` | `200 {team}` |
| GET | `/v1/teams/{team_id}/members` | — | `{members:[{user_id,display_name,role,joined_at}]}` |

Sign-up and sign-in themselves are handled by Neon Auth, not by this API [VERIFY client
flow for native apps; see 12-security.md].

### 3.2 Items

| Method | Path | Notes |
|--------|------|-------|
| POST | `/v1/items` | Create from URL, upload or text (below) → `202 {item}` |
| GET | `/v1/items` | List. Query: `types`, `saved_by`, `collection_id`, `status`, `tag`, `limit`, `cursor` |
| GET | `/v1/items/{id}` | Detail form |
| PATCH | `/v1/items/{id}` | `{note?, tags?}` → `200 {item}` |
| DELETE | `/v1/items/{id}` | `204` — owner of item or team owner only |
| POST | `/v1/items/{id}/retry` | Re-queue a `failed` item → `202 {item}` |
| GET | `/v1/items/{id}/similar` | `?limit=10` → items nearest to this item in the Qdrant `items` collection (03 section 5) |

`POST /v1/items` body — exactly one of `url`, `upload_id`, `text` is required:

```json
{
  "url": "https://www.instagram.com/reel/ABC123/?igsh=xyz",
  "upload_id": null,
  "text": null,
  "shared_text": "optional text that came with the share",
  "note": "optional user note",
  "tags": ["coming-soon"],
  "type_hint": "skill",
  "collection_id": null
}
```

Behaviour:
1. Normalise URL (05-ingestion.md §2), compute `url_hash`.
2. If the hash exists in the team → `409 duplicate` with `existing_item_id` (the client
   shows "Already saved by X").
3. Insert with `status = queued`, write event `item.created`, return `202`.

### 3.3 Uploads (images, screenshots, PDFs, markdown skill files)

| Method | Path | Body | Response |
|--------|------|------|----------|
| POST | `/v1/uploads` | `{filename, content_type, size_bytes}` | `201 {upload_id, upload_url, expires_at, headers}` |
| POST | `/v1/uploads/{upload_id}/complete` | — | `200 {upload_id}` (API verifies the object exists) |

Accepted content types [OPEN: confirm list]: `image/png`, `image/jpeg`, `image/webp`,
`image/heic`, `application/pdf`, `text/markdown`, `text/plain`.
`upload_url` is a pre-signed PUT URL to object storage [VERIFY Neon object storage
supports pre-signed URLs; else proxy uploads through the API with a size limit].

### 3.4 Search

`GET /v1/search`

| Param | Type | Default | Meaning |
|-------|------|---------|---------|
| `q` | string | required | Query text |
| `mode` | `all` \| `text` \| `image` | `all` | `text` = chunks only (dense + BM25); `image` = image search only (SigLIP 2) |
| `types` | comma list of item types | all | Filter |
| `saved_by` | user id | — | Filter |
| `since` | timestamp | — | Filter |
| `limit` | int | 20 | Max 50 |

Response:

```json
{
  "results": [
    {
      "item": { "...summary form..." },
      "score": 0.0312,
      "match": {
        "kind": "transcript | body | doc_section | skill_section | ocr | image",
        "snippet": "…matching text…",
        "chunk_id": 123,
        "image_id": null,
        "start_ms": 42000
      }
    }
  ]
}
```

`POST /v1/search/image` — multipart image upload → same response shape (image→image
search, SigLIP 2 image vectors). Optional for the hackathon.

### 3.5 Collections

| Method | Path | Body |
|--------|------|------|
| GET | `/v1/collections` | — |
| POST | `/v1/collections` | `{name}` |
| POST | `/v1/collections/{id}/items` | `{item_id}` |
| DELETE | `/v1/collections/{id}/items/{item_id}` | — |

### 3.6 Map

`GET /v1/map?types=&saved_by=`

```json
{
  "map_run": {"id": "uuid", "finished_at": "timestamp", "item_count": 412},
  "clusters": [ {"id": "uuid", "label": "Coming-soon pages", "keywords": ["waitlist","countdown"], "size": 18, "center": [1.2, -0.4]} ],
  "points": [ {"id": "uuid", "x": 1.31, "y": -0.52, "cluster_id": "uuid | null", "type": "ui_reference", "title": "string", "thumbnail_url": "signed URL | null", "saved_by": "user_id"} ]
}
```

Items without coordinates yet (saved after the last map run) are omitted; the response
includes `"pending_count": n`.

`POST /v1/map/refresh` — request a recompute now (team owner). Returns `202`.

### 3.7 Live events (SSE)

`GET /v1/events` with `Accept: text/event-stream`. Auth via header. Browsers'
`EventSource` cannot set headers, so the web app uses `?ticket=<one-time ticket>` obtained
from `POST /v1/events/ticket` (valid 60 s).

| `event:` | `data:` |
|----------|---------|
| `item.created` | `{item}` (summary form) |
| `item.updated` | `{item}` (summary form, after status changes) |
| `item.deleted` | `{id}` |
| `map.updated` | `{map_run_id}` |
| `ping` | `{}` every 25 s |

Clients reconnect with `Last-Event-ID` (the `events.id`); the API replays missed events
from the `events` table.

### 3.8 MCP tokens

| Method | Path | Body | Response |
|--------|------|------|----------|
| GET | `/v1/tokens` | — | `{tokens:[{id,name,prefix,created_at,last_used_at}]}` |
| POST | `/v1/tokens` | `{name}` | `201 {id, token: "hm_…"}` — full token shown **once** |
| DELETE | `/v1/tokens/{id}` | — | `204` (sets `revoked_at`) |

### 3.9 MCP endpoint

`POST /mcp` (and other methods required by the MCP Streamable HTTP transport) — see
06-mcp-and-agents.md. Auth: `Authorization: Bearer hm_<token>`; the token determines the
team, so `X-Team-Id` is not used here.

### 3.10 Health

| Path | Response |
|------|----------|
| `GET /healthz` | `200 ok` (process up) |
| `GET /readyz` | `200` if Neon, Qdrant and worker `/internal/embed` are reachable, else `503` |

## 4. Internal worker endpoint (not public)

Bound to a private interface/port only reachable by the Rust API.

`POST /internal/embed`

```json
{ "texts": ["dark pricing cards"], "kinds": ["text", "image_text"] }
```

```json
{ "text": [[0.01, "... 384 floats ..."]], "image_text": [[0.02, "... 768 floats ..."]], "models": {"text": "ibm-granite/granite-embedding-small-english-r2", "image_text": "google/siglip2-base-patch16-224"} }
```

Vectors are L2-normalised by the worker. The API MUST check that `models` match the
`vector_indexes` rows for the collections it queries (03 section 3) and fail loudly
otherwise. Protected by a shared secret header `X-Internal-Key` in addition to network
isolation (wrong or missing key: `401`). Limits: 1-64 texts, each non-blank and at most 2,000
characters; `kinds` is a non-repeating subset of `text`, `image_text` (default `["text"]`); unknown
fields are rejected. Invalid input: `422`. Only the requested kinds are returned. Implemented in
`services/worker` (2026-12-03).

## 5. Rate limits (initial)

| Scope | Limit |
|-------|-------|
| `POST /v1/items` | 60 per user per minute |
| `GET /v1/search` | 120 per user per minute |
| MCP calls | 120 per token per minute |
