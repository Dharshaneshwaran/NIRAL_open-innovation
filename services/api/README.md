# services/api

Rust API: Axum REST, SSE and the MCP server (role C). Reads Neon with sqlx and Qdrant with a read-only key. Specs: [docs/architecture/04-api-spec.md](../../docs/architecture/04-api-spec.md), [docs/06-mcp-and-agents.md](../../docs/06-mcp-and-agents.md). Contract: [api/openapi.yaml](../../api/openapi.yaml). Needs Cargo.toml and Cargo.lock before the crate block in MODULE.bazel is enabled.
