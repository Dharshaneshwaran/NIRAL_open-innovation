"""Job loop: claim a queued item, extract, chunk, embed, store in Neon then Qdrant
(docs/05-ingestion.md section 1, docs/architecture/03-data-model.md sections 4 and 6)."""

from __future__ import annotations

import logging
import threading
import time
from datetime import datetime
from urllib.parse import urlsplit

import psycopg
from psycopg.rows import dict_row
from qdrant_client import QdrantClient, models

from hypermind_worker.embeddings import Embedder
from hypermind_worker.extract import (
    Extracted,
    Part,
    extract_web,
    map_document,
    metadata_part,
    split_paragraphs,
    split_sections,
)
from hypermind_worker.links import FetchError, classify_url, fetch, normalize_url, url_hash

log = logging.getLogger("hypermind.jobs")

CHUNKS, ITEMS = "chunks_v1", "items_v1"
MAX_ATTEMPTS = 3
BACKOFF = {1: "30 seconds", 2: "2 minutes"}
WEB_TYPES = {"article", "docs", "page"}

CLAIM_SQL = """
UPDATE items SET status = 'processing', locked_at = now(), attempts = attempts + 1
WHERE id = (
  SELECT id FROM items
  WHERE (status = 'queued' AND (next_attempt_at IS NULL OR next_attempt_at <= now()))
     OR (status = 'processing' AND locked_at < now() - interval '10 minutes')
  ORDER BY created_at
  FOR UPDATE SKIP LOCKED
  LIMIT 1
)
RETURNING *
"""


class UnsupportedType(Exception):
    pass


def team_filter(team_id: str, item_id: str | None = None) -> models.Filter:
    must = [models.FieldCondition(key="team_id", match=models.MatchValue(value=team_id))]
    if item_id:
        must.append(models.FieldCondition(key="item_id", match=models.MatchValue(value=item_id)))
    return models.Filter(must=must)


def claim(conn: psycopg.Connection) -> dict | None:
    with conn.transaction():
        return conn.execute(CLAIM_SQL).fetchone()


def extract_item(item: dict) -> tuple[Extracted, str | None]:
    """Returns the extraction and the normalised final URL (None for text-only items)."""
    if item["source_kind"] == "text":
        text = item["shared_text"] or ""
        if item["type_hint"] == "skill":
            return extract_skill(text), None
        return Extracted("page", note_title(text), None, None, [], "full" if text else "failed"), None
    if item["source_kind"] != "url":
        raise UnsupportedType("Uploaded files are not processed yet")
    norm = item["url_normalized"] or normalize_url(item["url"])
    item_type = item["type_hint"] or classify_url(norm)
    if item_type is not None and item_type not in WEB_TYPES:
        raise UnsupportedType(f"Links of type '{item_type}' are not processed yet")
    res = fetch(norm)
    if "html" not in res.content_type:
        raise UnsupportedType("Only web pages are processed so far")
    html = res.body.decode("utf-8", errors="replace")
    final_norm = normalize_url(res.final_url)
    return extract_web(html, final_norm, item_type), final_norm


def extract_skill(markdown: str) -> Extracted:
    """Skill file saved as text: one skill_section chunk per heading (05 section 4.3)."""
    sections = split_sections(markdown)
    title = next((ln.lstrip("# ").strip() for ln in markdown.splitlines() if ln.startswith("# ")), None)
    parts = [Part("skill_section", piece, heading) for heading, body in sections for piece in split_paragraphs(body)]
    if not parts and markdown.strip():
        parts = [Part("skill_section", markdown.strip())]
    return Extracted("skill", title or note_title(markdown), None, None, parts, "full" if parts else "failed")


def note_title(text: str, limit: int = 80) -> str | None:
    """Title for a text note: its first non-empty line, cut at a word boundary."""
    line = next((ln.strip() for ln in text.splitlines() if ln.strip()), "")
    if len(line) <= limit:
        return line or None
    cut = line[:limit].rsplit(" ", 1)[0]
    return (cut or line[:limit]) + "…"


def build_parts(item: dict, ex: Extracted, domain: str | None) -> list[Part]:
    parts = list(ex.parts)
    if item["source_kind"] == "text" and item["shared_text"] and ex.item_type != "skill":
        parts = [Part("body", item["shared_text"])]
    parts.append(metadata_part(ex.title, domain, ex.author, item["tags"] or [], item["note"], item["shared_text"]))
    return [p for p in parts if p.content.strip()]


def store(conn: psycopg.Connection, qdrant: QdrantClient, embedder: Embedder, item: dict,
          ex: Extracted, final_norm: str | None) -> int:
    team, item_id = str(item["team_id"]), str(item["id"])
    domain = urlsplit(final_norm).hostname if final_norm else None
    parts = build_parts(item, ex, domain)
    chunk_vecs = embedder.embed_documents([(p.heading + "\n" if p.heading else "") + p.content for p in parts])
    item_vec = embedder.embed_documents([map_document(ex.title, item["note"], parts)])[0]

    # 1. Neon rows (replace earlier chunks of this item on retry).
    with conn.transaction():
        conn.execute("DELETE FROM chunks WHERE item_id = %s AND team_id = %s", (item_id, team))
        chunk_ids = [
            conn.execute(
                "INSERT INTO chunks (item_id, team_id, ord, kind, heading, content) VALUES (%s, %s, %s, %s, %s, %s) RETURNING id",
                (item_id, team, i, p.kind, p.heading, p.content),
            ).fetchone()["id"]
            for i, p in enumerate(parts)
        ]
        conn.execute(
            """UPDATE items SET type = %s, title = %s, author = %s, published_at = %s, source_domain = %s,
                   url_normalized = COALESCE(url_normalized, %s),
                   url_hash = COALESCE(url_hash, %s)
               WHERE id = %s AND team_id = %s""",
            (ex.item_type, ex.title, ex.author, _date(ex.published_at), domain,
             final_norm, url_hash(final_norm) if final_norm else None, item_id, team),
        )

    # 2. Qdrant points: delete this item's old points first, so retries never duplicate.
    base = {"team_id": team, "item_id": item_id, "item_type": ex.item_type, "saved_by": item["saved_by"],
            "created_ts": int(item["created_at"].timestamp())}
    for col in (CHUNKS, ITEMS):
        qdrant.delete(col, points_selector=models.FilterSelector(filter=team_filter(team, item_id)), wait=True)
    qdrant.upsert(CHUNKS, wait=True, points=[
        models.PointStruct(id=cid, vector={"text": vec},
                           payload={**base, "kind": p.kind, "text": (p.heading + "\n" if p.heading else "") + p.content})
        for cid, vec, p in zip(chunk_ids, chunk_vecs, parts)
    ])
    qdrant.upsert(ITEMS, wait=True, points=[models.PointStruct(id=item_id, vector={"text": item_vec}, payload=base)])

    # 3. Ready + event for SSE.
    with conn.transaction():
        conn.execute(
            """UPDATE items SET status = 'ready', extraction_status = %s, error = %s, indexed_at = now(),
                   processed_at = now(), updated_at = now(), locked_at = NULL, next_attempt_at = NULL
               WHERE id = %s AND team_id = %s""",
            (ex.extraction_status, ex.error, item_id, team),
        )
        conn.execute("INSERT INTO events (team_id, kind, item_id) VALUES (%s, 'item.updated', %s)", (team, item_id))
    return len(parts)


def _date(value: str | None) -> datetime | None:
    try:
        return datetime.fromisoformat(value) if value else None
    except ValueError:
        return None


def fail(conn: psycopg.Connection, item: dict, message: str, retry: bool) -> None:
    team, item_id = str(item["team_id"]), str(item["id"])
    with conn.transaction():
        if retry and item["attempts"] < MAX_ATTEMPTS:
            conn.execute(
                f"UPDATE items SET status = 'queued', locked_at = NULL, error = %s, updated_at = now(), "
                f"next_attempt_at = now() + interval '{BACKOFF[item['attempts']]}' WHERE id = %s AND team_id = %s",
                (message, item_id, team),
            )
        else:
            conn.execute(
                "UPDATE items SET status = 'failed', extraction_status = 'failed', error = %s, locked_at = NULL, "
                "updated_at = now() WHERE id = %s AND team_id = %s",
                (message, item_id, team),
            )
            conn.execute("INSERT INTO events (team_id, kind, item_id) VALUES (%s, 'item.updated', %s)", (team, item_id))


def process_one(conn: psycopg.Connection, qdrant: QdrantClient, embedder: Embedder) -> str | None:
    """Claims and processes at most one item. Returns its id, or None if the queue is empty."""
    item = claim(conn)
    if item is None:
        return None
    item_id = str(item["id"])
    try:
        ex, final_norm = extract_item(item)
        if ex.extraction_status == "failed":
            fail(conn, item, ex.error or "Nothing could be extracted", retry=False)
        else:
            n = store(conn, qdrant, embedder, item, ex, final_norm)
            log.info("item %s ready: %s, %d chunks, %s", item_id, ex.item_type, n, ex.extraction_status)
    except UnsupportedType as e:
        fail(conn, item, str(e), retry=False)
    except FetchError as e:
        fail(conn, item, e.user_message, retry=e.retryable)
    except psycopg.errors.UniqueViolation:
        fail(conn, item, "Already saved in this team", retry=False)
    except Exception:
        log.exception("item %s failed", item_id)
        fail(conn, item, "Processing failed; will retry", retry=True)
    return item_id


def run_forever(database_url: str, qdrant: QdrantClient, embedder: Embedder, stop: threading.Event,
                poll_seconds: float = 2.0) -> None:
    while not stop.is_set():
        try:
            with psycopg.connect(database_url, row_factory=dict_row, autocommit=True) as conn:
                while not stop.is_set():
                    if process_one(conn, qdrant, embedder) is None:
                        stop.wait(poll_seconds)
        except psycopg.OperationalError:
            log.exception("database connection lost; reconnecting")
            stop.wait(5)
