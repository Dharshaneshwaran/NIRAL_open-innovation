# HyperMind

> Shared team memory for AI coding tools: save it once, look it up over MCP instead of guessing.

A shared team memory: save reels, social posts, articles, docs, UI references and skill
files from your phone; HyperMind extracts their content into a vector database (Qdrant, with app data in Neon Postgres), shows it
as a library and a map, and lets AI coding tools (OpenCode, Kiro) look things up over MCP
instead of guessing.

## What HyperMind does

* Saves reels, social posts, articles, docs pages, UI references and skill files from a phone.
* Extracts their content into Qdrant (vectors) with app data in Neon Postgres.
* Shows saved items as a library and a map.
* Serves saved content to AI coding tools (OpenCode, Kiro) over MCP.

## Folders

| Folder | Contents |
|--------|----------|
| [`problem-statement/`](docs/problem-statement/) | Problem statement — LaTeX source and PDF |
| [`architecture/`](docs/architecture/README.md) | System architecture — LaTeX summary PDF, detailed specs (01–04, 10–12), decision records |
| [`docs/`](docs/README.md) | Product and implementation docs — overview, ingestion, MCP, iOS, Android, web, team plan, demo, open decisions |
| [`research/`](docs/research/) | Research PDFs that led to the idea (open-problems summary, problem selection, links/reels idea) |

Code and contract folders: `api/` (OpenAPI), `db/` (migrations), `apps/` (iOS, Android, web), `services/` (Rust API, Python worker), `tools/`. They hold placeholders until implementation starts; see [`architecture/11-repo-and-bazel.md`](docs/architecture/11-repo-and-bazel.md).

Setup: copy `.env.example` to `.env` and fill it in (`.env` is git-ignored). JavaScript tooling uses bun. Bazel 9.3.3 is pinned in `.bazelversion`.

## Status

Documentation phase. Open decisions and facts still to verify:
[`docs/15-open-decisions.md`](docs/15-open-decisions.md).


## License

HyperMind's source code is licensed under the Apache License 2.0. See [`LICENSE`](LICENSE).
