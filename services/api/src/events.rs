use std::{convert::Infallible, time::Duration};

use axum::{
    extract::State,
    http::HeaderMap,
    response::sse::{Event, KeepAlive, Sse},
};
use futures_util::{Stream, stream};

use crate::{AppState, auth::TeamCtx, error::ApiError};

fn last_event_id(headers: &HeaderMap) -> Result<Option<i64>, ApiError> {
    let Some(value) = headers.get("last-event-id") else {
        return Ok(None);
    };
    let value = value
        .to_str()
        .map_err(|_| ApiError::invalid("invalid Last-Event-ID"))?;
    let id = value
        .parse::<i64>()
        .map_err(|_| ApiError::invalid("invalid Last-Event-ID"))?;
    if id < 0 {
        return Err(ApiError::invalid("invalid Last-Event-ID"));
    }
    Ok(Some(id))
}

pub async fn stream_events(
    State(state): State<AppState>,
    team: TeamCtx,
    headers: HeaderMap,
) -> Result<Sse<impl Stream<Item = Result<Event, Infallible>>>, ApiError> {
    let initial_id = match last_event_id(&headers)? {
        Some(id) => id,
        None => {
            sqlx::query_scalar::<_, i64>(
                "SELECT COALESCE(MAX(id), 0) FROM events WHERE team_id = $1",
            )
            .bind(team.team_id)
            .fetch_one(&state.db)
            .await?
        }
    };
    let events = stream::unfold(
        (state, team.team_id, initial_id),
        |(state, team_id, mut cursor)| async move {
            loop {
                let rows =
                    sqlx::query_as::<_, (i64, String, Option<uuid::Uuid>, serde_json::Value)>(
                        "SELECT id, kind, item_id, payload FROM events
                     WHERE team_id = $1 AND id > $2
                     ORDER BY id LIMIT 100",
                    )
                    .bind(team_id)
                    .bind(cursor)
                    .fetch_all(&state.db)
                    .await;

                match rows {
                    Ok(rows) if !rows.is_empty() => {
                        let (id, kind, item_id, mut payload) = rows[0].clone();
                        cursor = id;
                        if payload.is_null() || payload == serde_json::json!({}) {
                            if let Some(item_id) = item_id {
                                payload = serde_json::json!({ "id": item_id });
                            }
                        }
                        let event = Event::default()
                            .id(id.to_string())
                            .event(kind)
                            .data(payload.to_string());
                        return Some((Ok(event), (state, team_id, cursor)));
                    }
                    Ok(_) => tokio::time::sleep(Duration::from_secs(1)).await,
                    Err(error) => {
                        tracing::error!(%error, team_id = %team_id, "event stream query failed");
                        return None;
                    }
                }
            }
        },
    );

    Ok(Sse::new(events).keep_alive(
        KeepAlive::new()
            .interval(Duration::from_secs(25))
            .text("ping"),
    ))
}

#[cfg(test)]
mod tests {
    use super::last_event_id;
    use axum::http::{HeaderMap, HeaderValue};

    #[test]
    fn last_event_id_defaults_and_validates() {
        assert_eq!(last_event_id(&HeaderMap::new()).unwrap(), None);

        let mut headers = HeaderMap::new();
        headers.insert("last-event-id", HeaderValue::from_static("42"));
        assert_eq!(last_event_id(&headers).unwrap(), Some(42));

        headers.insert("last-event-id", HeaderValue::from_static("-1"));
        assert!(last_event_id(&headers).is_err());
    }
}
