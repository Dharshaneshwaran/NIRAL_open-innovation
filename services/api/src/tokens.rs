//! Personal MCP tokens: `GET/POST /v1/tokens`, `DELETE /v1/tokens/{id}` (04 section 3.8).
//! Format `hm_` + 43 URL-safe characters (32 random bytes). Only the SHA-256 is stored and the
//! full token is returned once (12 section 3).

use axum::{
    Json,
    extract::{Path, State},
    http::StatusCode,
};
use chrono::{DateTime, Utc};
use rand::RngExt;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use uuid::Uuid;

use crate::{AppState, auth::TeamCtx, error::ApiError};

pub const PREFIX: &str = "hm_";

pub fn hash(token: &str) -> String {
    hex::encode(Sha256::digest(token.as_bytes()))
}

fn generate() -> String {
    const ALPHABET: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    let mut rng = rand::rng();
    let body: String = (0..43)
        .map(|_| ALPHABET[rng.random_range(0..ALPHABET.len())] as char)
        .collect();
    format!("{PREFIX}{body}")
}

#[derive(Serialize, sqlx::FromRow)]
pub struct TokenInfo {
    id: Uuid,
    name: String,
    prefix: String,
    created_at: DateTime<Utc>,
    last_used_at: Option<DateTime<Utc>>,
}

#[derive(Serialize)]
pub struct TokenList {
    tokens: Vec<TokenInfo>,
}

/// The caller's own active tokens in this team.
pub async fn list(State(st): State<AppState>, ctx: TeamCtx) -> Result<Json<TokenList>, ApiError> {
    let tokens = sqlx::query_as(
        "SELECT id, name, prefix, created_at, last_used_at FROM api_tokens
          WHERE team_id = $1 AND user_id = $2 AND revoked_at IS NULL ORDER BY created_at DESC",
    )
    .bind(ctx.team_id)
    .bind(&ctx.user_id)
    .fetch_all(&st.db)
    .await?;
    Ok(Json(TokenList { tokens }))
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct CreateToken {
    name: String,
}

#[derive(Serialize)]
pub struct CreatedToken {
    id: Uuid,
    token: String,
}

pub async fn create(
    State(st): State<AppState>,
    ctx: TeamCtx,
    Json(body): Json<CreateToken>,
) -> Result<(StatusCode, Json<CreatedToken>), ApiError> {
    let name = body.name.trim();
    if name.is_empty() || name.chars().count() > 80 {
        return Err(ApiError::invalid("name must be 1-80 characters"));
    }
    let active: (i64,) = sqlx::query_as(
        "SELECT count(*) FROM api_tokens WHERE team_id = $1 AND user_id = $2 AND revoked_at IS NULL",
    )
    .bind(ctx.team_id)
    .bind(&ctx.user_id)
    .fetch_one(&st.db)
    .await?;
    if active.0 >= 20 {
        return Err(ApiError::invalid(
            "at most 20 active tokens per member; revoke one first",
        ));
    }
    let token = generate();
    let (id,): (Uuid,) = sqlx::query_as(
        "INSERT INTO api_tokens (team_id, user_id, name, prefix, token_hash) VALUES ($1, $2, $3, $4, $5) RETURNING id",
    )
    .bind(ctx.team_id)
    .bind(&ctx.user_id)
    .bind(name)
    .bind(&token[..8])
    .bind(hash(&token))
    .fetch_one(&st.db)
    .await?;
    Ok((StatusCode::CREATED, Json(CreatedToken { id, token })))
}

/// Revokes one of the caller's own tokens. Takes effect on the next MCP request.
pub async fn revoke(
    State(st): State<AppState>,
    ctx: TeamCtx,
    Path(id): Path<Uuid>,
) -> Result<StatusCode, ApiError> {
    let res = sqlx::query(
        "UPDATE api_tokens SET revoked_at = now()
          WHERE id = $1 AND team_id = $2 AND user_id = $3 AND revoked_at IS NULL",
    )
    .bind(id)
    .bind(ctx.team_id)
    .bind(&ctx.user_id)
    .execute(&st.db)
    .await?;
    if res.rows_affected() == 0 {
        return Err(ApiError::not_found());
    }
    Ok(StatusCode::NO_CONTENT)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tokens_have_prefix_length_and_differ() {
        let a = generate();
        let b = generate();
        assert!(a.starts_with(PREFIX));
        assert_eq!(a.len(), 46);
        assert_ne!(a, b);
        assert_eq!(hash(&a).len(), 64);
    }
}
