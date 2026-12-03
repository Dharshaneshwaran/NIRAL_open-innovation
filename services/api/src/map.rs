//! `GET /v1/map`: points and clusters of the team's latest map run (04 section 3.6,
//! MapResponse in api/openapi.yaml). Coordinates are computed by the worker (doc 10).

use axum::{
    Json,
    extract::{Query, State},
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::{AppState, auth::TeamCtx, error::ApiError};

#[derive(Deserialize)]
pub struct MapParams {
    types: Option<String>,
    saved_by: Option<String>,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct MapRun {
    id: Uuid,
    finished_at: DateTime<Utc>,
    item_count: i32,
}

#[derive(Serialize)]
pub struct Cluster {
    id: Uuid,
    label: String,
    keywords: Vec<String>,
    size: i32,
    center: [f32; 2],
    center_z: Option<f32>,
}

#[derive(Serialize)]
pub struct Point {
    id: Uuid,
    x: f32,
    y: f32,
    z: Option<f32>,
    cluster_id: Option<Uuid>,
    #[serde(rename = "type")]
    item_type: String,
    title: Option<String>,
    thumbnail_url: Option<String>,
    saved_by: String,
}

#[derive(Serialize)]
pub struct MapResponse {
    map_run: Option<MapRun>,
    clusters: Vec<Cluster>,
    points: Vec<Point>,
    pending_count: i64,
}

pub async fn get_map(
    State(st): State<AppState>,
    ctx: TeamCtx,
    Query(p): Query<MapParams>,
) -> Result<Json<MapResponse>, ApiError> {
    let types: Option<Vec<String>> = p.types.as_deref().map(|t| {
        t.split(',')
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect()
    });
    let run_q = sqlx::query_as::<_, MapRun>(
        "SELECT id, finished_at, item_count FROM map_runs
          WHERE team_id = $1 AND finished_at IS NOT NULL ORDER BY finished_at DESC LIMIT 1",
    )
    .bind(ctx.team_id)
    .fetch_optional(&st.db);
    let clusters_q = sqlx::query_as::<_, (Uuid, String, Vec<String>, i32, f32, f32, Option<f32>)>(
        "SELECT id, label, keywords, size, center_x, center_y, center_z FROM clusters WHERE team_id = $1 ORDER BY size DESC",
    )
    .bind(ctx.team_id)
    .fetch_all(&st.db);
    let points_q = sqlx::query_as::<
        _,
        (Uuid, f32, f32, Option<f32>, Option<Uuid>, String, Option<String>, Option<String>, String),
    >(
        "SELECT id, map_x, map_y, map_z, cluster_id, type::text, title, thumbnail_key, saved_by FROM items
          WHERE team_id = $1 AND status = 'ready' AND map_x IS NOT NULL AND map_y IS NOT NULL
            AND ($2::text[] IS NULL OR type::text = ANY($2)) AND ($3::text IS NULL OR saved_by = $3)",
    )
    .bind(ctx.team_id)
    .bind(&types)
    .bind(&p.saved_by)
    .fetch_all(&st.db);
    let pending_q = sqlx::query_as::<_, (i64,)>(
        "SELECT count(*) FROM items WHERE team_id = $1 AND status = 'ready' AND map_x IS NULL",
    )
    .bind(ctx.team_id)
    .fetch_one(&st.db);
    let (map_run, clusters, points, pending) = tokio::try_join!(
        async { run_q.await.map_err(ApiError::from) },
        async { clusters_q.await.map_err(ApiError::from) },
        async { points_q.await.map_err(ApiError::from) },
        async { pending_q.await.map_err(ApiError::from) },
    )?;
    Ok(Json(MapResponse {
        map_run,
        clusters: clusters
            .into_iter()
            .map(|(id, label, keywords, size, cx, cy, cz)| Cluster {
                id,
                label,
                keywords,
                size,
                center: [cx, cy],
                center_z: cz,
            })
            .collect(),
        points: points
            .into_iter()
            .map(
                |(id, x, y, z, cluster_id, item_type, title, thumb, saved_by)| Point {
                    id,
                    x,
                    y,
                    z,
                    cluster_id,
                    item_type,
                    title,
                    thumbnail_url: thumb
                        .as_deref()
                        .and_then(|k| st.storage.as_ref()?.signed_get(k)),
                    saved_by,
                },
            )
            .collect(),
        pending_count: pending.0,
    }))
}
