//! HyperMind Rust API (docs/architecture/04-api-spec.md).
//! Skeleton: only `GET /healthz` exists. Routes are added from `api/openapi.yaml`.

use axum::{Router, routing::get};
use std::net::SocketAddr;

/// Builds the HTTP router. Kept separate from `main` so tests can call it directly.
pub fn app() -> Router {
    Router::new().route("/healthz", get(healthz))
}

/// `GET /healthz`: 200 `ok` while the process is up (04 section 3.10).
async fn healthz() -> &'static str {
    "ok"
}

#[tokio::main]
async fn main() {
    tracing_subscriber::fmt::init();

    // HYPERMIND_API_ADDR is optional; the default only listens on this machine.
    let addr: SocketAddr = std::env::var("HYPERMIND_API_ADDR")
        .unwrap_or_else(|_| "127.0.0.1:8080".to_string())
        .parse()
        .expect("HYPERMIND_API_ADDR must be host:port");

    let listener = tokio::net::TcpListener::bind(addr)
        .await
        .expect("failed to bind HYPERMIND_API_ADDR");
    tracing::info!(%addr, "hypermind-api listening");

    axum::serve(listener, app())
        .with_graceful_shutdown(async {
            let _ = tokio::signal::ctrl_c().await;
        })
        .await
        .expect("server error");
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::{body::Body, http::Request, http::StatusCode};
    use http_body_util::BodyExt;
    use tower::ServiceExt;

    #[tokio::test]
    async fn healthz_returns_ok() {
        let res = app()
            .oneshot(Request::get("/healthz").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::OK);
        let body = res.into_body().collect().await.unwrap().to_bytes();
        assert_eq!(&body[..], b"ok");
    }

    #[tokio::test]
    async fn unknown_route_is_404() {
        let res = app()
            .oneshot(Request::get("/v1/items").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::NOT_FOUND);
    }
}
