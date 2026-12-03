# services/api

Rust API: Axum REST, SSE and the MCP server (role C). Reads Neon with sqlx and Qdrant with a read-only key. Specs: [04-api-spec.md](../../docs/architecture/04-api-spec.md), [06-mcp-and-agents.md](../../docs/06-mcp-and-agents.md). Contract: [api/openapi.yaml](../../api/openapi.yaml).

Skeleton: `GET /healthz` returns `ok`. Crates (crates.io, 2026-12-03): axum 0.8.9, tokio 1.54.1, tracing 0.1.44, tracing-subscriber 0.3.23.

```sh
cargo test
cargo run            # listens on 127.0.0.1:8080, override with HYPERMIND_API_ADDR
```

Verified on the setup PC on 2026-12-03 with cargo 1.100.0: `cargo test` (2 passed), `cargo clippy --all-targets -- -D warnings` and `cargo fmt --check` all pass. If an editor's rust-analyzer locks files in `target/`, use another build folder: `CARGO_TARGET_DIR=target/cli cargo test`.

Bazel (from the repo root): `bun x bazelisk test //services/api:api_test` and `bun x bazelisk build //services/api:api`. Passing on the setup PC on 2026-12-03. On Windows this needs Developer Mode and `BAZEL_SH` set to Git's `bash.exe` (docs/architecture/11-repo-and-bazel.md section 2).
