# services/api

Rust API: Axum REST, SSE and the MCP server (role C). Reads Neon with sqlx and Qdrant with a read-only key. Specs: [04-api-spec.md](../../docs/architecture/04-api-spec.md), [06-mcp-and-agents.md](../../docs/06-mcp-and-agents.md). Contract: [api/openapi.yaml](../../api/openapi.yaml).

Endpoints (api/openapi.yaml): `GET /healthz`, `GET /readyz` (Neon, Qdrant, worker), `GET /v1/events` (team-scoped SSE replay using `Last-Event-ID`), `POST /v1/items` (url or text; uploads return 422 until object storage exists), `GET /v1/items/{id}` (detail with chunks), `GET /v1/search` (Qdrant dense + BM25 with RRF on `chunks_v1`, image search on `images_v1`, merged with RRF k=60, then loaded from Neon by team). MCP: `/mcp` (Streamable HTTP, rmcp 3.12.1) with tools `ground`, `find_skill`, `find_docs`, `find_references`, `search`, `get_item`, `save`; personal tokens via `GET/POST /v1/tokens` and `DELETE /v1/tokens/{id}` (docs/06-mcp-and-agents.md). Auth: development token only, see docs/architecture/12-security.md section 1. Crates pinned in Cargo.toml (crates.io, 2026-12-03): axum 0.8.9, tokio 1.54.1, sqlx 0.9.1 (rustls + ring), qdrant-client 1.20.0 (gRPC, port 6334), reqwest 0.13.5 (worker calls, plain HTTP on the private network).

Verified 2026-12-03 end to end (worker + API + Neon + Qdrant, temporary team, deleted afterwards): save URL 202, same URL in another form 409 with `existing_item_id`, text item 202, invalid input 400, item becomes `ready`, search returns the expected item first, type filter, other team 403, no token 401. Search latency from the setup PC: see 15-open-decisions V27.

```sh
cargo test
cargo run            # listens on 127.0.0.1:8080, override with HYPERMIND_API_ADDR
```

Development auth is loopback-only by default. For temporary iPhone testing on a trusted
private Wi-Fi network, set `HYPERMIND_DEV_AUTH_ALLOW_LAN=1` and bind
`HYPERMIND_API_ADDR` to the Mac's private IP. This permits unencrypted HTTP with the
development token; never enable it on a public or untrusted network.

Verified on the setup PC on 2026-12-03 with cargo 1.100.0: `cargo test` (2 passed), `cargo clippy --all-targets -- -D warnings` and `cargo fmt --check` all pass. If an editor's rust-analyzer locks files in `target/`, use another build folder: `CARGO_TARGET_DIR=target/cli cargo test`.

Bazel (from the repo root): `bun x bazelisk test //services/api:api_test` and `bun x bazelisk build //services/api:api`. Passing on the setup PC on 2026-12-03. On Windows this needs Developer Mode and `BAZEL_SH` set to Git's `bash.exe` (docs/architecture/11-repo-and-bazel.md section 2).
