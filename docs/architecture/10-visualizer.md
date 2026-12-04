# 10 — Visualizer (how the map is computed)

The map turns the team's memory into a 2D picture where similar items sit close together
and groups get readable names. Coordinates are computed by the Python worker and stored;
clients only draw points.

## 1. Input vector per item

Each `ready` item has one 384-d vector in the Qdrant `items` collection (03 section 4) =
embedding of its **map document**:

| Item type | Map document |
|-----------|--------------|
| article, docs, page, document, repo | title + summary (if any) + note + first ~1,000 chars of main text |
| reel, video | title + caption + note + first ~1,000 chars of transcript/OCR |
| skill | title + headings + first ~1,000 chars |
| social_post | title + shared_text + OG description + note |
| ui_reference | note + OCR text + AI description (if any) + title |

**Known gap:** a UI screenshot with no text, no note and no AI description has an almost
empty map document. Options [OPEN — test with real data]:
- A (default): such items are excluded from the text map and shown in a separate
  "Visual only (n)" group laid out by its SigLIP 2 image vectors (Qdrant `images`).
- B: use SigLIP 2 for all items in one space (text items via its text encoder). CLIP-style
  models were reported to place images and texts in separate regions (a "modality gap");
  SigLIP 2 is also trained contrastively, so this may create two islands instead of topic
  clusters. Its text tower also truncates at 64 tokens. Only adopt if testing shows it works.

## 2. Algorithm

| Step | Method | Starting parameters [OPEN: tune on real data] |
|------|--------|-----------------------------------------------|
| 1. Select | All points of the team in Qdrant `items` (scroll with the `team_id` filter, `with_vectors`) | — |
| 2. Reduce | UMAP to 2D, metric `cosine` | `n_neighbors=15`, `min_dist=0.1`, `random_state=42` |
| 3. Cluster | HDBSCAN on a 5–10-d UMAP projection (clusters are more stable than on 2D) | `min_cluster_size=max(5, n/50)`, `min_samples=3` |
| 4. Name | c-TF-IDF: per cluster, top terms from titles + map documents vs. all other clusters | top 3–5 terms |
| 5. Name (LLM, optional) | Send the top terms + 8 item titles; ask for a 2–4 word label using only these words' topics | — |
| 6. Store | `items.map_x/map_y/cluster_id`, new `clusters` rows, `map_runs` row; event `map.updated` | — |

Noise points (HDBSCAN label −1) get `cluster_id = NULL` and are drawn grey.

**3D (2026-12-03):** the drawing layout is a 3D UMAP (`items.map_z`, `clusters.center_z`, migration 0006; clusters still come from the 5-d projection). The web map renders it with three.js 0.187.0: lit spheres with a glow per group, faint lines to each item's 2 nearest neighbours in the layout, floating group names, orbit/zoom, and search or filters that fly the camera to the matches.

**Groups (2026-12-03):** HDBSCAN uses leaf selection (`min_cluster_size` = max(3, n/20), `min_samples` 2) and ungrouped items join the nearest group; the default selection gave one group of 69 of 78 items for a UI/UX-only team. The 3D layout is guided by the groups (UMAP `target_weight` 0.2, `min_dist` 0.9): on team root the gap between neighbouring groups went from 1.9 to 4.8 times the spread inside a group. Names use BERTopic's c-TF-IDF with titles weighted 3x, URLs removed and plurals merged.

## 3. Keeping the map stable

UMAP produces a different layout on every full run, which is confusing.

- Fixed `random_state`.
- Between full runs, new items are placed by **nearest neighbours**: average position of
  their 5 nearest already-mapped items (Qdrant nearest-neighbour query on `items`), with a small
  jitter. They inherit the most common cluster of those neighbours.
- A full recompute happens when new items since the last full run exceed 20 % of mapped
  items, or on demand (`POST /v1/map/refresh`).
- Optional improvement: UMAP's `transform()` on a fitted model to place new points
  [VERIFY quality/speed on real data].

## 4. Triggers

| Trigger | Action |
|---------|--------|
| ≥ 5 ready items and no map yet (`MAP_MIN_ITEMS`; was 20, lowered 2026-12-03 so small teams get a map) | First full run |
| New ready item | Incremental placement (nearest neighbours) |
| New items > 20 % of mapped items | Full run |
| `POST /v1/map/refresh` | Full run |

Only one map job per team runs at a time (advisory lock: `pg_try_advisory_lock(hash(team_id))`).

## 5. Performance

UMAP on 5,000 × 384 vectors on a laptop CPU is expected to take seconds to tens of
seconds [VERIFY on the demo host]. The job runs in the worker, not in a request.
