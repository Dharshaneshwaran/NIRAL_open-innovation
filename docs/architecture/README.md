# HyperMind — Architecture

`architecture.pdf` (built from `architecture.tex`) is the readable summary of the whole
system. The Markdown files are the detailed specification the team builds from.

| # | Document | What it answers |
|---|----------|-----------------|
| — | [architecture.pdf](architecture.pdf) | One-document summary (LaTeX) |
| 01 | [Architecture](01-architecture.md) | Components, data flow, deployment |
| 02 | [Tech stack](02-tech-stack.md) | Every technology choice and the reason for it |
| 03 | [Data model](03-data-model.md) | Neon tables (SQL), Qdrant collections and payload, search and queue queries |
| 04 | [API specification](04-api-spec.md) | Rust API endpoints, payloads, SSE events, errors |
| 10 | [Visualizer](10-visualizer.md) | How map coordinates and clusters are computed |
| 11 | [Repository and Bazel](11-repo-and-bazel.md) | Monorepo layout, Bazel modules, targets, commands |
| 12 | [Security](12-security.md) | Auth, tokens, team isolation, untrusted content |

## Architecture decision records

| ADR | Decision |
|-----|----------|
| [0001](adr/0001-native-clients.md) | Native iOS and Android apps plus a web app |
| [0002](adr/0002-neon-database.md) | Neon (Postgres) for app data, auth and files (amended by 0007) |
| [0003](adr/0003-rust-api-python-worker.md) | Rust API and Python worker |
| [0004](adr/0004-bazel.md) | Bazel (Bzlmod) as the build system |
| [0005](adr/0005-postgres-job-queue.md) | Postgres table as the job queue |
| [0006](adr/0006-mcp-in-api.md) | MCP server inside the Rust API, with a `ground` tool |
| [0007](adr/0007-qdrant-vector-database.md) | Qdrant as the vector database; Neon keeps app data |
| [0009](adr/0009-email-password-auth.md) | Email/password accounts in the Rust API (instead of Neon Auth, for now) |
| [0008](adr/0008-embedding-models.md) | Embedding models: granite-embedding-small-english-r2 (text), SigLIP 2 (images), BM25 in Qdrant |

Product, pipeline, client and delivery documents (00, 05–09, 13–15) are in
[`docs/`](../README.md). Open items are tracked in
[`../15-open-decisions.md`](../15-open-decisions.md).

## Rebuilding the PDF

```bash
cd architecture
pdflatex architecture.tex && pdflatex architecture.tex   # run twice for the table of contents
```
Requires a TeX distribution with `tikz`, `booktabs`, `tabularx`, `xurl`, `hyperref`.
