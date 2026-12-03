//! Items: `POST /v1/items`, `GET /v1/items/{id}` (api/openapi.yaml).

use axum::{
    Json,
    extract::{Path, State},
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
    url: Option<String>,
    upload_id: Option<Uuid>,
    text: Option<String>,
    shared_text: Option<String>,
    note: Option<String>,
    #[serde(default)]
    tags: Vec<String>,
    type_hint: Option<String>,
    collection_id: Option<Uuid>,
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

impl From<SummaryRow> for ItemSummary {
    fn from(r: SummaryRow) -> Self {
        ItemSummary {
            id: r.id,
            item_type: r.item_type,
            status: r.status,
            extraction_status: r.extraction_status,
            title: r.title,
            source_domain: r.source_domain,
            url: r.url,
            thumbnail_url: None, // object storage not set up yet (V4)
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
       i.extraction_status::text AS extraction_status, i.title, i.source_domain, i.url, i.summary, i.tags,
       i.saved_by, m.display_name, i.created_at, c.id AS cluster_id, c.label AS cluster_label
  FROM items i
  LEFT JOIN members m ON m.team_id = i.team_id AND m.user_id = i.saved_by
  LEFT JOIN clusters c ON c.id = i.cluster_id AND c.team_id = i.team_id";

/// Loads summaries for the given ids in this team (used by search). Order is not preserved.
pub async fn load_summaries(
    db: &sqlx::PgPool,
    team: Uuid,
    ids: &[Uuid],
) -> Result<Vec<ItemSummary>, ApiError> {
    let rows: Vec<SummaryRow> = // Only constant SQL is concatenated here; values are bound parameters.
    sqlx::query_as(sqlx::AssertSqlSafe(format!("{SUMMARY_SELECT} WHERE i.team_id = $1 AND i.id = ANY($2)")))
        .bind(team)
        .bind(ids)
        .fetch_all(db)
        .await?;
    Ok(rows.into_iter().map(Into::into).collect())
}

async fn load_summary(db: &sqlx::PgPool, team: Uuid, id: Uuid) -> Result<ItemSummary, ApiError> {
    load_summaries(db, team, &[id])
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
                .bind(ctx.team_id)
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
                .bind(ctx.team_id)
                .fetch_optional(&mut *tx)
                .await?;
        ok.ok_or_else(ApiError::not_found)?;
    }
    let inserted: Result<(Uuid,), sqlx::Error> = sqlx::query_as(
        "INSERT INTO items (team_id, saved_by, source_kind, url, url_normalized, url_hash, shared_text, note, tags, type_hint)
         VALUES ($1, $2, $3::source_kind, $4, $5, $6, $7, $8, $9, $10::item_type) RETURNING id",
    )
    .bind(ctx.team_id)
    .bind(&ctx.user_id)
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
                    .bind(ctx.team_id)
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
        .bind(&ctx.user_id)
        .execute(&mut *tx)
        .await?;
    }
    sqlx::query("INSERT INTO events (team_id, kind, item_id) VALUES ($1, 'item.created', $2)")
        .bind(ctx.team_id)
        .bind(id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;

    let item = load_summary(&st.db, ctx.team_id, id).await?;
    Ok((StatusCode::ACCEPTED, Json(ItemEnvelope { item })))
}

/// ItemDetail in api/openapi.yaml.
#[derive(Serialize)]
pub struct ItemDetail {
    #[serde(flatten)]
    summary: ItemSummary,
    note: Option<String>,
    shared_text: Option<String>,
    author: Option<String>,
    published_at: Option<DateTime<Utc>>,
    duration_ms: Option<i32>,
    card: Option<Value>,
    error: Option<String>,
    chunks: Vec<ChunkOut>,
    images: Vec<Value>, // images are not produced yet
    collections: Vec<CollectionRef>,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct ChunkOut {
    id: i64,
    kind: String,
    heading: Option<String>,
    content: String,
    start_ms: Option<i32>,
    end_ms: Option<i32>,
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
    let summary = load_summary(&st.db, ctx.team_id, id).await?;
    let d: DetailRow = sqlx::query_as(
        "SELECT note, shared_text, author, published_at, duration_ms, card, error FROM items WHERE id = $1 AND team_id = $2",
    )
    .bind(id)
    .bind(ctx.team_id)
    .fetch_one(&st.db)
    .await?;
    let chunks: Vec<ChunkOut> = sqlx::query_as(
        "SELECT id, kind::text AS kind, heading, content, start_ms, end_ms FROM chunks
          WHERE item_id = $1 AND team_id = $2 ORDER BY ord",
    )
    .bind(id)
    .bind(ctx.team_id)
    .fetch_all(&st.db)
    .await?;
    let collections: Vec<CollectionRef> = sqlx::query_as(
        "SELECT c.id, c.name FROM collection_items ci JOIN collections c ON c.id = ci.collection_id
          WHERE ci.item_id = $1 AND c.team_id = $2 ORDER BY c.name",
    )
    .bind(id)
    .bind(ctx.team_id)
    .fetch_all(&st.db)
    .await?;
    Ok(Json(ItemEnvelope {
        item: ItemDetail {
            summary,
            note: d.note,
            shared_text: d.shared_text,
            author: d.author,
            published_at: d.published_at,
            duration_ms: d.duration_ms,
            card: d.card,
            error: d.error,
            chunks,
            images: vec![],
            collections,
        },
    }))
}
