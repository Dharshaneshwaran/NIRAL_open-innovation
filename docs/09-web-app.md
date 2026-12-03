# 09 — Web App (React + Vite + TypeScript)

Built with Bazel via `rules_js` (Aspect); rules_js includes a Vite + React example
(`examples/vite6`) to start from [VERIFY at pinned version]. Day-to-day development MAY
use `bun run dev` (Vite dev server) for hot reload; CI/production builds go through Bazel.

## 1. Screens

| Route | Screen | Contents |
|-------|--------|----------|
| `/login` | Sign in | Neon Auth |
| `/team` | Team | Create/join team, members, invite code |
| `/` | Library | Grid of cards; filters (type, member, collection, status); live updates |
| `/items/:id` | Item detail | Same content as mobile + "Similar items" + reprocess button for failed items |
| `/search` | Search | Query box, mode (all/text/image), type chips; results with snippets and timestamps |
| `/map` | **Map visualizer** | See §2 |
| `/save` | Save | Paste URL(s) (one per line), drag-and-drop images/PDF/`.md` |
| `/collections` | Collections | |
| `/settings/tokens` | MCP tokens (built 2026-12-03) | Create (shown once), list, revoke; copy-paste config snippets for OpenCode and Kiro |
| `/activity` | AI tool activity (optional) | Log of MCP calls (06 §6) |

## 2. Map visualizer UI

Data: `GET /v1/map` (10-visualizer.md explains how coordinates are computed).

| Feature | Implementation |
|---------|----------------|
| Points | deck.gl `ScatterplotLayer` in `OrthographicView`; one point per item |
| Colour | By cluster (default) or by type or by member (toggle) |
| Cluster labels | `TextLayer` at cluster centers, size by cluster size; hidden when zoomed far out except largest clusters |
| Hover | Tooltip: thumbnail, title, type, saved by |
| Click | Side panel with item summary + "Open" |
| Search highlight | Typing in the map search box dims non-matching points (uses `/v1/search` results) |
| Filters | Type, member, date range |
| Live | On `map.updated` SSE event, refetch; new unmapped items shown in a "Not on map yet (n)" badge |
| Empty state | "Map appears after N items are processed" [OPEN: N, default 20] |

Colour palette: categorical, readable in light and dark themes; at most ~12 distinct
cluster colours, the rest grey with labels.

## 3. State and data

- TanStack Query for server state; query keys per endpoint + filters.
- SSE (`EventSource` with one-time ticket, 04 §3.7) updates the query cache.
- Types generated from `api/openapi.yaml` with `openapi-typescript` [OPEN] or hand-written.

## 4. Definition of done (hackathon)

- [ ] Paste link and drag-drop file save.
- [ ] Library with filters and live updates.
- [ ] Search with snippets.
- [ ] Map with clusters, hover, click, colour toggle.
- [ ] Token page with OpenCode/Kiro snippets.
