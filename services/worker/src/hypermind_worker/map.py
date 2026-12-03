"""Team map: 2D layout + named clusters of the team's items (docs/architecture/10-visualizer.md).

Input: one vector per ready item from Qdrant `items_v1` (the item's map document). Output:
items.map_x/map_y/map_z/cluster_id, clusters rows, a map_runs row and a `map.updated` event.

Run on demand:  uv run --env-file ../../.env python -m hypermind_worker.map <team_id>
The job loop also runs it when a team has enough new items (see `due`).
"""

from __future__ import annotations

import json
import logging
import math
import os
import re
import sys
from collections import Counter

import numpy as np
import psycopg
from psycopg.rows import dict_row
from qdrant_client import QdrantClient, models

log = logging.getLogger("hypermind.map")

ITEMS = "items_v1"
# First run after N ready items. Doc 10 said 20; lowered to 5 on 2026-12-03 so small teams (and the
# demo) get a map early. Full rerun when ready items exceed the last run by 20 %.
MIN_ITEMS = int(os.environ.get("MAP_MIN_ITEMS", "5"))
RERUN_GROWTH = 0.2
STOPWORDS = set("""a an and are as at be by for from has have how in is it its of on or that the this to was
were will with you your we our can not but all any more most use using used new one two also into than
then them they their there these those which what when where who why been do does did get got just like
over out up so if no yes about after before between each other such only own same very via per vs
really now people make made way want need know see first well much many even still here back time thing""".split())


def team_filter(team_id: str) -> models.Filter:
    return models.Filter(must=[models.FieldCondition(key="team_id", match=models.MatchValue(value=team_id))])


def load_vectors(qdrant: QdrantClient, team_id: str) -> tuple[list[str], np.ndarray]:
    ids: list[str] = []
    vecs: list[list[float]] = []
    offset = None
    while True:
        points, offset = qdrant.scroll(ITEMS, scroll_filter=team_filter(team_id), limit=256, offset=offset,
                                       with_vectors=["text"], with_payload=False)
        for p in points:
            ids.append(str(p.id))
            vecs.append(p.vector["text"])
        if offset is None:
            break
    return ids, np.asarray(vecs, dtype=np.float32)


def layout(vecs: np.ndarray, seed: int = 42) -> tuple[np.ndarray, np.ndarray, dict]:
    """UMAP to 2D for drawing; HDBSCAN on a 5-d UMAP projection for clusters (doc 10 section 2)."""
    import umap
    from sklearn.cluster import HDBSCAN

    n = len(vecs)
    neighbors = max(2, min(15, n - 1))
    # 3D layout for the map (migration 0006); clusters still come from the separate 5-d projection.
    xy = umap.UMAP(n_components=3, n_neighbors=neighbors, min_dist=0.1, metric="cosine", random_state=seed).fit_transform(vecs)
    dims = max(2, min(5, n - 2))
    emb = umap.UMAP(n_components=dims, n_neighbors=neighbors, min_dist=0.0, metric="cosine", random_state=seed).fit_transform(vecs)
    # Doc 10: min_cluster_size = max(5, n/50). Small teams (< 50 items) use 3 so groups can form at all.
    min_size = max(5, n // 50) if n >= 50 else 3
    labels = HDBSCAN(min_cluster_size=min_size, min_samples=min(3, min_size)).fit_predict(emb)
    params = {"umap": {"n_components": 3, "n_neighbors": neighbors, "min_dist": 0.1, "metric": "cosine", "random_state": seed},
              "hdbscan": {"dims": dims, "min_cluster_size": min_size, "min_samples": min(3, min_size)},
              "text_model": "ibm-granite/granite-embedding-small-english-r2"}
    return xy, labels, params


def tokens(text: str) -> list[str]:
    return [w for w in re.findall(r"[a-z][a-z0-9+#.-]{2,}", text.lower()) if w not in STOPWORDS and not w.isdigit()]


def name_clusters(docs: dict[int, list[str]], top: int = 4) -> dict[int, list[str]]:
    """c-TF-IDF: terms frequent in one cluster and rare in the others (doc 10 section 2, step 4)."""
    tf = {c: Counter(t for d in ds for t in tokens(d)) for c, ds in docs.items()}
    n_clusters = len(tf)
    df = Counter(t for counts in tf.values() for t in counts)
    out = {}
    for c, counts in tf.items():
        total = sum(counts.values()) or 1
        scored = sorted(counts, key=lambda t: (counts[t] / total) * math.log(1 + n_clusters / df[t]), reverse=True)
        out[c] = scored[:top]
    return out


def run(conn: psycopg.Connection, qdrant: QdrantClient, team_id: str) -> dict:
    ids, vecs = load_vectors(qdrant, team_id)
    if len(ids) < 3:
        return {"skipped": f"only {len(ids)} items with vectors"}
    xy, labels, params = layout(vecs)
    # Center and scale to roughly [-1, 1] so clients can draw without knowing UMAP's units.
    xy = xy - xy.mean(axis=0)
    xy = xy / (np.abs(xy).max() or 1.0)

    rows = conn.execute(
        """SELECT i.id::text AS id, coalesce(i.title, '') || ' ' || coalesce(i.note, '') || ' ' ||
                  coalesce(string_agg(left(c.content, 400), ' ' ORDER BY c.ord), '') AS doc
             FROM items i LEFT JOIN chunks c ON c.item_id = i.id AND c.team_id = i.team_id AND c.kind <> 'metadata'
            WHERE i.team_id = %s AND i.id = ANY(%s::uuid[]) GROUP BY i.id""",
        (team_id, ids),
    ).fetchall()
    text = {r["id"]: r["doc"][:1500] for r in rows}
    groups: dict[int, list[str]] = {}
    for item_id, label in zip(ids, labels):
        groups.setdefault(int(label), []).append(item_id)
    names = name_clusters({c: [text.get(i, "") for i in members] for c, members in groups.items() if c >= 0})

    with conn.transaction():
        conn.execute("SELECT pg_advisory_xact_lock(hashtext(%s))", (f"map:{team_id}",))  # one map job per team
        run_id = conn.execute("INSERT INTO map_runs (team_id, item_count, params) VALUES (%s, %s, %s) RETURNING id",
                              (team_id, len(ids), json.dumps(params))).fetchone()["id"]
        conn.execute("UPDATE items SET cluster_id = NULL WHERE team_id = %s", (team_id,))
        conn.execute("DELETE FROM clusters WHERE team_id = %s", (team_id,))
        cluster_ids: dict[int, str] = {}
        for c, members in groups.items():
            if c < 0:
                continue
            idx = [ids.index(m) for m in members]
            cx, cy, cz = xy[idx].mean(axis=0)
            kw = names.get(c, [])
            label = " · ".join(kw[:3]) or f"Group {c + 1}"
            cluster_ids[c] = str(conn.execute(
                "INSERT INTO clusters (team_id, label, keywords, size, center_x, center_y, center_z, map_run_id) "
                "VALUES (%s, %s, %s, %s, %s, %s, %s, %s) RETURNING id",
                (team_id, label, kw, len(members), float(cx), float(cy), float(cz), run_id)).fetchone()["id"])
        for item_id, (x, y, z), label in zip(ids, xy, labels):
            conn.execute("UPDATE items SET map_x = %s, map_y = %s, map_z = %s, cluster_id = %s "
                         "WHERE id = %s AND team_id = %s",
                         (float(x), float(y), float(z), cluster_ids.get(int(label)), item_id, team_id))
        conn.execute("UPDATE map_runs SET finished_at = now() WHERE id = %s", (run_id,))
        conn.execute("INSERT INTO events (team_id, kind, payload) VALUES (%s, 'map.updated', %s)",
                     (team_id, json.dumps({"map_run_id": str(run_id)})))
    return {"map_run_id": str(run_id), "items": len(ids), "clusters": len(cluster_ids),
            "noise": int((labels < 0).sum()), "labels": [names.get(c) for c in sorted(cluster_ids)]}


NEIGHBOURS = 5
JITTER = 0.03  # in map units (the map spans about -1..1)


def place_new(conn: psycopg.Connection, qdrant: QdrantClient, team_id: str, item_id: str,
              rng: np.random.Generator | None = None) -> dict | None:
    """Doc 10 section 3: put a new item at the mean position of its 5 nearest mapped items, with a
    small jitter, in their most common cluster. Returns the placement, or None (no map yet, no
    mapped neighbours, or the item is already placed)."""
    rng = rng or np.random.default_rng()
    hits = qdrant.query_points(ITEMS, query=item_id, using="text", query_filter=team_filter(team_id),
                               limit=NEIGHBOURS * 4, with_payload=False).points
    ids = [str(h.id) for h in hits if str(h.id) != item_id]
    if not ids:
        return None
    rows = conn.execute(
        "SELECT id::text, map_x, map_y, coalesce(map_z, 0) AS map_z, cluster_id::text FROM items "
        "WHERE team_id = %s AND id = ANY(%s::uuid[]) AND map_x IS NOT NULL AND map_y IS NOT NULL",
        (team_id, ids)).fetchall()
    by_id = {r["id"]: r for r in rows}
    near = [by_id[i] for i in ids if i in by_id][:NEIGHBOURS]  # keep Qdrant's similarity order
    if not near:
        return None
    x = float(np.mean([r["map_x"] for r in near]) + rng.normal(0, JITTER))
    y = float(np.mean([r["map_y"] for r in near]) + rng.normal(0, JITTER))
    z = float(np.mean([r["map_z"] for r in near]) + rng.normal(0, JITTER))
    clusters = Counter(r["cluster_id"] for r in near if r["cluster_id"])
    cluster = clusters.most_common(1)[0][0] if clusters else None
    with conn.transaction():
        placed = conn.execute(
            "UPDATE items SET map_x = %s, map_y = %s, map_z = %s, cluster_id = %s "
            "WHERE id = %s AND team_id = %s AND map_x IS NULL RETURNING id",
            (x, y, z, cluster, item_id, team_id)).fetchone()
        if not placed:
            return None
        if cluster:
            conn.execute("UPDATE clusters SET size = size + 1 WHERE id = %s AND team_id = %s", (cluster, team_id))
        conn.execute("INSERT INTO events (team_id, kind, payload) VALUES (%s, 'map.updated', %s)",
                     (team_id, json.dumps({"placed_item_id": item_id})))
    return {"x": x, "y": y, "z": z, "cluster_id": cluster, "neighbours": len(near)}


def due(conn: psycopg.Connection) -> list[str]:
    """Teams whose map is missing (and they have MIN_ITEMS ready items) or has grown by 20 %."""
    rows = conn.execute(
        """SELECT t.id::text AS team_id, count(i.id) FILTER (WHERE i.status = 'ready') AS ready,
                  (SELECT item_count FROM map_runs m WHERE m.team_id = t.id AND m.finished_at IS NOT NULL
                    ORDER BY m.finished_at DESC LIMIT 1) AS mapped
             FROM teams t LEFT JOIN items i ON i.team_id = t.id GROUP BY t.id""").fetchall()
    return [r["team_id"] for r in rows
            if (r["mapped"] is None and r["ready"] >= MIN_ITEMS)
            or (r["mapped"] is not None and r["ready"] > r["mapped"] * (1 + RERUN_GROWTH))]


def main() -> None:
    logging.basicConfig(level=logging.INFO)
    team = sys.argv[1]
    qdrant = QdrantClient(url=os.environ["QDRANT_URL"], api_key=os.environ["QDRANT_API_KEY"], timeout=30)
    with psycopg.connect(os.environ["DATABASE_URL"], row_factory=dict_row, autocommit=True) as conn:
        print(json.dumps(run(conn, qdrant, team), indent=2))


if __name__ == "__main__":
    main()
