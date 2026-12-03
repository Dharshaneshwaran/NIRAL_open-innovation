# 13 — Team Plan (15 hours, 4 members)

Member names are not filled in yet [OPEN]. Roles:

| Role | Owns | Main docs |
|------|------|-----------|
| **A — iOS** (uses the M5 MacBook) | iOS app + Share Extension | 07 |
| **B — Android** | Android app + share intent | 08 |
| **C — API + Bazel root** | `MODULE.bazel`, Rust API (REST, SSE, MCP), migrations, auth | 03, 04, 06, 11, 12 |
| **D — Worker + Web** | Python worker (ingestion, embeddings, map), web app incl. map | 05, 09, 10 |

## Hour 0 — contract first (everyone, 45 min)

Nothing else starts until these exist on `main`:
1. `api/openapi.yaml` covering 04-api-spec.md (C writes, all review).
2. `db/migrations/0001_init.sql` from 03-data-model.md (C).
3. `MODULE.bazel` skeleton + `.bazelversion` (C).
4. Neon project created, dev branch per member (C).
5. Qdrant Cloud free cluster created (version checked ≥ 1.20), read-only key for the API and
   write key for the worker, stored in each member's `.env` (D).
6. Resolve blocking items in 15-open-decisions.md marked **Hour 0**.

## Timeline

| Hours | A — iOS | B — Android | C — API | D — Worker + Web |
|-------|---------|-------------|---------|------------------|
| 0–1 | Bazel iOS app builds on Mac; **test Share Extension + App Group** | Bazel Android app builds; share intent receives text | Contract + migrations + auth spike (Neon Auth JWT verify) | **Test yt-dlp on 10 real reels**; worker skeleton claims jobs |
| 1–3 | Sign in, team join, API client | Sign in, team join, API client | `/me`, teams, invites, `POST/GET /items`, uploads | Normalise, classify, article/docs/skill extractors, chunk + embed, create Qdrant collections + payload indexes, upsert points |
| 3–5 | Share Extension saves URL/text/image | Share saves URL/text/image | Search endpoint (`/internal/embed` call + Qdrant hybrid query + Neon lookup), SSE | Reel/video pipeline (yt-dlp, ffmpeg, Whisper, frames, OCR) |
| 5–7 | Library + live updates | Library + live updates | MCP: `ground`, `find_skill`, `find_docs`, `find_references` | Web: login, library, save page |
| 7–9 | Item detail + search | Item detail + search | MCP tokens, logging, rate limits | Map job (UMAP, HDBSCAN, names) |
| 9–11 | Save screen (files, `.md`), collections | Save screen, collections | Map endpoints, collections, deploy to demo host | Web map visualizer, search page |
| 11–12 | **Integration: everyone saves real content from phones** | ← | ← | ← |
| 12–13 | Polish, errors, partial states | Polish | OpenCode + Kiro configs + rule files; demo run 1 | Token page; LLM card if provider chosen |
| 13–14 | Bug fixes | Bug fixes | Demo run 2, backup recording | Seed/verify ≥ 50 real items, map tuning |
| 14–15 | Slides (problem statement → architecture → demo), buffer | ← | ← | ← |

## Checkpoints (stop and check together)

| Time | Must be true |
|------|--------------|
| End of hour 1 | Each platform builds (Bazel or fallback tool per 11 §6); reel test result known; auth approach confirmed |
| End of hour 5 | A link shared from a phone becomes a `ready` item with chunks in Neon and points in Qdrant |
| End of hour 9 | Search works from all clients; `ground` returns a skill + docs |
| End of hour 12 | Full demo script (14) runs end to end once |

## Working agreements

- `main` is always buildable; work on short branches, merge often.
- Any change to the API shape = change `api/openapi.yaml` first, tell the team.
- Every [VERIFY] item tested is updated in 15-open-decisions.md with the result.
- Members use OpenCode with the repo's `AGENTS.md`; once HyperMind's MCP is live, the
  team uses HyperMind itself while building (dogfooding).
