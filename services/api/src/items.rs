//! Items: `POST /v1/items`, `GET /v1/items/{id}` (api/openapi.yaml).

use axum::{
    Json,
    extract::{Path, Query, State},
    http::StatusCode,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use uuid::Uuid;

use crate::{AppState, auth::TeamCtx, error::ApiError, urls};

const ITEM_TYPES: &[&str] = &[
    "reel",
    "video",
    "social_post",
    "article",
    "docs",
    "skill",
    "ui_reference",
    "repo",
    "document",
    "page",
    "unknown",
];
const MAX_TEXT: usize = 20_000;
const MAX_NOTE: usize = 2_000;
const MAX_TAGS: usize = 20;

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct CreateItem {
    pub url: Option<String>,
    pub upload_id: Option<Uuid>,
    pub text: Option<String>,
    pub shared_text: Option<String>,
    pub note: Option<String>,
    #[serde(default)]
    pub tags: Vec<String>,
    pub type_hint: Option<String>,
    pub collection_id: Option<Uuid>,
}

#[derive(Serialize)]
pub struct SavedBy {
    pub user_id: String,
    pub display_name: String,
}

#[derive(Serialize)]
pub struct ClusterRef {
    pub id: Uuid,
    pub label: String,
}

/// ItemSummary in api/openapi.yaml.
#[derive(Serialize)]
pub struct ItemSummary {
    pub id: Uuid,
    #[serde(rename = "type")]
    pub item_type: String,
    pub status: String,
    pub extraction_status: Option<String>,
    pub title: Option<String>,
    pub source_domain: Option<String>,
    pub url: Option<String>,
    pub thumbnail_url: Option<String>,
    pub summary: Option<String>,
    pub tags: Vec<String>,
    pub saved_by: SavedBy,
    pub created_at: DateTime<Utc>,
    pub cluster: Option<ClusterRef>,
}

#[derive(sqlx::FromRow)]
struct SummaryRow {
    thumbnail_key: Option<String>,
    id: Uuid,
    item_type: String,
    status: String,
    extraction_status: Option<String>,
    title: Option<String>,
    source_domain: Option<String>,
    url: Option<String>,
    summary: Option<String>,
    tags: Vec<String>,
    saved_by: String,
    display_name: Option<String>,
    created_at: DateTime<Utc>,
    cluster_id: Option<Uuid>,
    cluster_label: Option<String>,
}

impl SummaryRow {
    /// Converts a row, signing the thumbnail link when object storage is configured.
    fn into_summary(self, st: &AppState) -> ItemSummary {
        let r = self;
        ItemSummary {
            id: r.id,
            item_type: r.item_type,
            status: r.status,
            extraction_status: r.extraction_status,
            title: r.title,
            source_domain: r.source_domain,
            url: r.url,
            thumbnail_url: r
                .thumbnail_key
                .as_deref()
                .and_then(|k| st.storage.as_ref()?.signed_get(k)),
            summary: r.summary,
            tags: r.tags,
            saved_by: SavedBy {
                display_name: r.display_name.unwrap_or_else(|| r.saved_by.clone()),
                user_id: r.saved_by,
            },
            created_at: r.created_at,
            cluster: r
                .cluster_id
                .zip(r.cluster_label)
                .map(|(id, label)| ClusterRef { id, label }),
        }
    }
}

const SUMMARY_SELECT: &str = "SELECT i.id, i.type::text AS item_type, i.status::text AS status,
       i.extraction_status::text AS extraction_status, i.title, i.source_domain, i.url, i.summary, i.tags, i.thumbnail_key,
       i.saved_by, m.display_name, i.created_at, c.id AS cluster_id, c.label AS cluster_label
  FROM items i
  LEFT JOIN members m ON m.team_id = i.team_id AND m.user_id = i.saved_by
  LEFT JOIN clusters c ON c.id = i.cluster_id AND c.team_id = i.team_id";

/// Loads summaries for the given ids in this team (used by search). Order is not preserved.
pub async fn load_summaries(
    st: &AppState,
    team: Uuid,
    ids: &[Uuid],
) -> Result<Vec<ItemSummary>, ApiError> {
    let rows: Vec<SummaryRow> = // Only constant SQL is concatenated here; values are bound parameters.
    sqlx::query_as(sqlx::AssertSqlSafe(format!("{SUMMARY_SELECT} WHERE i.team_id = $1 AND i.id = ANY($2)")))
        .bind(team)
        .bind(ids)
        .fetch_all(&st.db)
        .await?;
    Ok(rows.into_iter().map(|r| r.into_summary(st)).collect())
}

async fn load_summary(st: &AppState, team: Uuid, id: Uuid) -> Result<ItemSummary, ApiError> {
    load_summaries(st, team, &[id])
        .await?
        .pop()
        .ok_or_else(ApiError::not_found)
}

fn clean(s: Option<String>, max: usize, field: &str) -> Result<Option<String>, ApiError> {
    match s.map(|s| s.trim().to_string()).filter(|s| !s.is_empty()) {
        Some(s) if s.chars().count() > max => Err(ApiError::invalid(format!(
            "{field} is longer than {max} characters"
        ))),
        other => Ok(other),
    }
}

#[derive(Serialize)]
pub struct ItemEnvelope<T> {
    item: T,
}

pub async fn create_item(
    State(st): State<AppState>,
    ctx: TeamCtx,
    Json(body): Json<CreateItem>,
) -> Result<(StatusCode, Json<ItemEnvelope<ItemSummary>>), ApiError> {
    let item = create_item_core(&st, ctx.team_id, &ctx.user_id, body).await?;
    Ok((StatusCode::ACCEPTED, Json(ItemEnvelope { item })))
}

/// Validates and stores a new item as `queued` (shared by REST and MCP `save`).
pub async fn create_item_core(
    st: &AppState,
    team: Uuid,
    user: &str,
    body: CreateItem,
) -> Result<ItemSummary, ApiError> {
    let given = [
        body.url.is_some(),
        body.upload_id.is_some(),
        body.text.is_some(),
    ]
    .iter()
    .filter(|x| **x)
    .count();
    if given != 1 {
        return Err(ApiError::invalid(
            "exactly one of url, upload_id, text is required",
        ));
    }
    if body.upload_id.is_some() {
        return Err(ApiError::unsupported("uploads are not available yet"));
    }
    if let Some(h) = &body.type_hint
        && !ITEM_TYPES.contains(&h.as_str())
    {
        return Err(ApiError::invalid("unknown type_hint"));
    }
    if body.tags.len() > MAX_TAGS
        || body
            .tags
            .iter()
            .any(|t| t.trim().is_empty() || t.chars().count() > 50)
    {
        return Err(ApiError::invalid("at most 20 tags of 1-50 characters"));
    }
    let note = clean(body.note, MAX_NOTE, "note")?;
    let shared_text = clean(body.shared_text, MAX_TEXT, "shared_text")?;
    let text = clean(body.text, MAX_TEXT, "text")?;

    let (source_kind, url, norm, hash) = match &body.url {
        Some(u) => {
            let n = urls::normalize(u).map_err(ApiError::invalid)?;
            let h = urls::hash(&n);
            ("url", Some(u.trim().to_string()), Some(n), Some(h))
        }
        None => {
            if text.is_none() {
                return Err(ApiError::invalid("text must not be empty"));
            }
            ("text", None, None, None)
        }
    };
    // A text item keeps its body in shared_text (the worker indexes it, 05 section 5).
    let shared_text = if source_kind == "text" {
        text
    } else {
        shared_text
    };

    if let Some(h) = &hash {
        let existing: Option<(Uuid,)> =
            sqlx::query_as("SELECT id FROM items WHERE team_id = $1 AND url_hash = $2")
                .bind(team)
                .bind(h)
                .fetch_optional(&st.db)
                .await?;
        if let Some((id,)) = existing {
            return Err(ApiError::duplicate(id));
        }
    }

    let mut tx = st.db.begin().await?;
    if let Some(cid) = body.collection_id {
        let ok: Option<(Uuid,)> =
            sqlx::query_as("SELECT id FROM collections WHERE id = $1 AND team_id = $2")
                .bind(cid)
                .bind(team)
                .fetch_optional(&mut *tx)
                .await?;
        ok.ok_or_else(ApiError::not_found)?;
    }
    let inserted: Result<(Uuid,), sqlx::Error> = sqlx::query_as(
        "INSERT INTO items (team_id, saved_by, source_kind, url, url_normalized, url_hash, shared_text, note, tags, type_hint)
         VALUES ($1, $2, $3::source_kind, $4, $5, $6, $7, $8, $9, $10::item_type) RETURNING id",
    )
    .bind(team)
    .bind(user)
    .bind(source_kind)
    .bind(&url)
    .bind(&norm)
    .bind(&hash)
    .bind(&shared_text)
    .bind(&note)
    .bind(&body.tags)
    .bind(&body.type_hint)
    .fetch_one(&mut *tx)
    .await;
    let (id,) = match inserted {
        Ok(v) => v,
        // Lost a race with a concurrent save of the same URL (unique index items_team_url_uniq).
        Err(sqlx::Error::Database(e)) if e.is_unique_violation() => {
            drop(tx);
            let (existing,): (Uuid,) =
                sqlx::query_as("SELECT id FROM items WHERE team_id = $1 AND url_hash = $2")
                    .bind(team)
                    .bind(&hash)
                    .fetch_one(&st.db)
                    .await?;
            return Err(ApiError::duplicate(existing));
        }
        Err(e) => return Err(e.into()),
    };
    if let Some(cid) = body.collection_id {
        sqlx::query(
            "INSERT INTO collection_items (collection_id, item_id, added_by) VALUES ($1, $2, $3)",
        )
        .bind(cid)
        .bind(id)
        .bind(user)
        .execute(&mut *tx)
        .await?;
    }
    sqlx::query("INSERT INTO events (team_id, kind, item_id) VALUES ($1, 'item.created', $2)")
        .bind(team)
        .bind(id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;

    load_summary(st, team, id).await
}

/// ItemDetail in api/openapi.yaml.
#[derive(Serialize)]
pub struct ItemDetail {
    #[serde(flatten)]
    pub summary: ItemSummary,
    pub note: Option<String>,
    pub shared_text: Option<String>,
    pub author: Option<String>,
    pub published_at: Option<DateTime<Utc>>,
    pub duration_ms: Option<i32>,
    pub card: Option<Value>,
    pub error: Option<String>,
    pub chunks: Vec<ChunkOut>,
    pub images: Vec<Value>, // images are not produced yet
    pub collections: Vec<CollectionRef>,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct ChunkOut {
    pub id: i64,
    pub kind: String,
    pub heading: Option<String>,
    pub content: String,
    pub start_ms: Option<i32>,
    pub end_ms: Option<i32>,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct CollectionRef {
    id: Uuid,
    name: String,
}

#[derive(sqlx::FromRow)]
struct DetailRow {
    note: Option<String>,
    shared_text: Option<String>,
    author: Option<String>,
    published_at: Option<DateTime<Utc>>,
    duration_ms: Option<i32>,
    card: Option<Value>,
    error: Option<String>,
}

pub async fn get_item(
    State(st): State<AppState>,
    ctx: TeamCtx,
    Path(id): Path<Uuid>,
) -> Result<Json<ItemEnvelope<ItemDetail>>, ApiError> {
    Ok(Json(ItemEnvelope {
        item: load_detail(&st, ctx.team_id, id).await?,
    }))
}

/// `POST /v1/items/{id}/retry`: put a failed item back in the worker queue with fresh attempts.
/// Items that are not failed are left as they are (the call is safe to repeat).
pub async fn retry_item(
    State(st): State<AppState>,
    ctx: TeamCtx,
    Path(id): Path<Uuid>,
) -> Result<(StatusCode, Json<ItemEnvelope<ItemSummary>>), ApiError> {
    sqlx::query(
        "UPDATE items SET status = 'queued', attempts = 0, next_attempt_at = NULL, locked_at = NULL,
                error = NULL, updated_at = now()
          WHERE id = $1 AND team_id = $2 AND status = 'failed'",
    )
    .bind(id)
    .bind(ctx.team_id)
    .execute(&st.db)
    .await?;
    let item = load_summary(&st, ctx.team_id, id).await?; // 404 when not in this team
    Ok((StatusCode::ACCEPTED, Json(ItemEnvelope { item })))
}

/// Full item with its chunks, for this team only (shared by REST and MCP `get_item`).
pub async fn load_detail(st: &AppState, team: Uuid, id: Uuid) -> Result<ItemDetail, ApiError> {
    // Independent queries run concurrently: each is one network round trip to Neon.
    let detail_q = sqlx::query_as::<_, DetailRow>(
        "SELECT note, shared_text, author, published_at, duration_ms, card, error FROM items WHERE id = $1 AND team_id = $2",
    )
    .bind(id)
    .bind(team)
    .fetch_optional(&st.db);
    let chunks_q = sqlx::query_as::<_, ChunkOut>(
        "SELECT id, kind::text AS kind, heading, content, start_ms, end_ms FROM chunks
          WHERE item_id = $1 AND team_id = $2 ORDER BY ord",
    )
    .bind(id)
    .bind(team)
    .fetch_all(&st.db);
    let collections_q = sqlx::query_as::<_, CollectionRef>(
        "SELECT c.id, c.name FROM collection_items ci JOIN collections c ON c.id = ci.collection_id
          WHERE ci.item_id = $1 AND c.team_id = $2 ORDER BY c.name",
    )
    .bind(id)
    .bind(team)
    .fetch_all(&st.db);
    let images_q = sqlx::query_as::<
        _,
        (
            Uuid,
            String,
            Option<String>,
            Option<i32>,
            Option<String>,
            Option<String>,
        ),
    >(
        "SELECT id, role::text, storage_key, frame_ms, ocr_text, description FROM images
          WHERE item_id = $1 AND team_id = $2 ORDER BY frame_ms NULLS FIRST",
    )
    .bind(id)
    .bind(team)
    .fetch_all(&st.db);
    let (summary, d, chunks, collections, image_rows) = tokio::try_join!(
        load_summary(st, team, id),
        async { detail_q.await.map_err(ApiError::from) },
        async { chunks_q.await.map_err(ApiError::from) },
        async { collections_q.await.map_err(ApiError::from) },
        async { images_q.await.map_err(ApiError::from) },
    )?;
    // Only images with a stored file are listed (ItemImage.url is required in api/openapi.yaml).
    let images = image_rows
        .into_iter()
        .filter_map(|(id, role, key, frame_ms, ocr_text, description)| {
            let url = st.storage.as_ref()?.signed_get(key.as_deref()?)?;
            Some(serde_json::json!({ "id": id, "role": role, "url": url, "frame_ms": frame_ms, "ocr_text": ocr_text, "description": description }))
        })
        .collect();
    let d = d.ok_or_else(ApiError::not_found)?;
    Ok(ItemDetail {
        summary,
        note: d.note,
        shared_text: d.shared_text,
        author: d.author,
        published_at: d.published_at,
        duration_ms: d.duration_ms,
        card: d.card,
        error: d.error,
        chunks,
        images,
        collections,
    })
}

#[derive(Deserialize)]
pub struct ListParams {
    types: Option<String>,
    saved_by: Option<String>,
    collection_id: Option<Uuid>,
    status: Option<String>,
    tag: Option<String>,
    limit: Option<i64>,
    cursor: Option<String>,
}

#[derive(Serialize)]
pub struct ItemList {
    items: Vec<ItemSummary>,
    next_cursor: Option<String>,
}

/// Cursor = "<created_at RFC 3339>_<id>" of the last item on the page (newest first).
fn parse_cursor(c: &str) -> Result<(DateTime<Utc>, Uuid), ApiError> {
    let bad = || ApiError::invalid("invalid cursor");
    let (ts, id) = c.rsplit_once('_').ok_or_else(bad)?;
    let ts = DateTime::parse_from_rfc3339(ts)
        .map_err(|_| bad())?
        .with_timezone(&Utc);
    Ok((ts, Uuid::parse_str(id).map_err(|_| bad())?))
}

/// `GET /v1/items`: the team's library, newest first, cursor-paginated (04 section 1).
pub async fn list_items(
    State(st): State<AppState>,
    ctx: TeamCtx,
    Query(p): Query<ListParams>,
) -> Result<Json<ItemList>, ApiError> {
    let limit = p.limit.unwrap_or(30);
    if !(1..=100).contains(&limit) {
        return Err(ApiError::invalid("limit must be 1-100"));
    }
    let types: Option<Vec<String>> = p.types.as_deref().map(|t| {
        t.split(',')
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect()
    });
    if let Some(ts) = &types
        && ts.iter().any(|t| !ITEM_TYPES.contains(&t.as_str()))
    {
        return Err(ApiError::invalid("unknown item type in types"));
    }
    if let Some(s) = &p.status
        && !["queued", "processing", "ready", "failed"].contains(&s.as_str())
    {
        return Err(ApiError::invalid("unknown status"));
    }
    let cursor = p.cursor.as_deref().map(parse_cursor).transpose()?;
    let rows: Vec<SummaryRow> = sqlx::query_as(sqlx::AssertSqlSafe(format!(
        "{SUMMARY_SELECT}
          WHERE i.team_id = $1
            AND ($2::text[] IS NULL OR i.type::text = ANY($2))
            AND ($3::text IS NULL OR i.saved_by = $3)
            AND ($4::text IS NULL OR i.status::text = $4)
            AND ($5::text IS NULL OR $5 = ANY(i.tags))
            AND ($6::uuid IS NULL OR EXISTS (SELECT 1 FROM collection_items ci JOIN collections cc ON cc.id = ci.collection_id
                                              WHERE ci.item_id = i.id AND cc.id = $6 AND cc.team_id = $1))
            AND ($7::timestamptz IS NULL OR (i.created_at, i.id) < ($7, $8))
          ORDER BY i.created_at DESC, i.id DESC
          LIMIT $9"
    )))
    .bind(ctx.team_id)
    .bind(&types)
    .bind(&p.saved_by)
    .bind(&p.status)
    .bind(&p.tag)
    .bind(p.collection_id)
    .bind(cursor.map(|c| c.0))
    .bind(cursor.map(|c| c.1))
    .bind(limit + 1)
    .fetch_all(&st.db)
    .await?;
    let mut items: Vec<ItemSummary> = rows.into_iter().map(|r| r.into_summary(&st)).collect();
    let next_cursor = if items.len() as i64 > limit {
        items.truncate(limit as usize);
        items
            .last()
            .map(|i| format!("{}_{}", i.created_at.to_rfc3339(), i.id))
    } else {
        None
    };
    Ok(Json(ItemList { items, next_cursor }))
}

#[cfg(test)]
mod tests {
    use super::parse_cursor;

    #[test]
    fn cursor_round_trip() {
        let id = uuid::Uuid::from_u128(7);
        let ts = chrono::DateTime::parse_from_rfc3339("2026-12-03T10:00:00.123456+00:00")
            .unwrap()
            .with_timezone(&chrono::Utc);
        let (t2, id2) = parse_cursor(&format!("{}_{}", ts.to_rfc3339(), id)).unwrap();
        assert_eq!((t2, id2), (ts, id));
        assert!(parse_cursor("nope").is_err());
    }
}
