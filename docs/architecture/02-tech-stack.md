# 02 — Tech Stack

Versions are **not** fixed in this document. Each owner pins the latest stable version at
setup time and records it in `MODULE.bazel` / lock files. Nothing below assumes a version.

## 1. Clients

| Area | Choice | Reason |
|------|--------|--------|
| iOS language/UI | Swift + SwiftUI | Native; Share Extension support |
| iOS share | Share Extension (`ios_extension`) + App Group to hand data to the app | Only way to appear in the iOS share sheet |
| iOS networking | `URLSession` + `async/await`, `Codable` models | No third-party dependency needed |
| iOS auth storage | Keychain (shared access group with the extension) | Token must be readable by the extension |
| Android language/UI | Kotlin + Jetpack Compose | Native |
| Android share | Activity with `ACTION_SEND` / `ACTION_SEND_MULTIPLE` intent filters | Standard share target |
| Android networking | OkHttp + kotlinx.serialization (or Retrofit) [OPEN: owner's choice] | Common, works under Bazel |
| Android auth storage | EncryptedSharedPreferences / DataStore [OPEN: owner's choice] | Secure token storage |
| Web | React + Vite + TypeScript | Logged-in dashboard; no SSR needed |
| Web UI | Tailwind CSS (+ shadcn/ui components) | Fast to build |
| Web data | TanStack Query + `fetch`, `EventSource` for SSE | Caching, live updates |
| Web map | deck.gl (`ScatterplotLayer`, `TextLayer`, `OrthographicView`) | Thousands of points with zoom/hover/click |

## 2. Backend

| Area | Choice | Reason |
|------|--------|--------|
| API language | Rust | Team decision |
| HTTP framework | Axum (tokio) | Mature async Rust web framework |
| DB access | sqlx (Postgres) | Compile-time checked SQL |
| Vector DB access (API) | `qdrant-client` crate (official, gRPC; 1.20.0 on crates.io on 2026-12-03) | Read-only search queries (ADR 0007) |
| JWT | `jsonwebtoken` crate + JWKS fetch/cache | Verify Neon Auth tokens [VERIFY JWKS URL] |
| MCP | `rmcp` (official Rust MCP SDK), Streamable HTTP server transport | Official SDK; note: listed as Tier 3 maturity [VERIFY]. Fallback: Python MCP SDK in the worker process |
| OpenAPI | `utoipa` to generate `openapi.json` from handlers [OPEN] or hand-written `api/openapi.yaml` | Single contract for Swift/Kotlin/TS |
| Worker language | Python | yt-dlp, Whisper, trafilatura, UMAP are Python tools |
| Worker structure | Plain asyncio loop + small FastAPI app for `/internal/embed` | Simple |
| Vector DB access (worker) | `qdrant-client` Python package (official; 1.20.0 on PyPI on 2026-12-03) | Create collections and payload indexes, upsert and delete points |
| Python packaging | `uv` lock file, consumed by `rules_python` (`pip.parse`) | Reproducible |

## 3. Content processing (worker)

| Task | Tool | Notes |
|------|------|-------|
| URL normalise / redirects | `httpx` | Follow redirects, strip tracking params |
| Article/docs text | `trafilatura` | Fallback `readability-lxml` |
| HTML metadata | `extruct` or BeautifulSoup for OpenGraph / JSON-LD | |
| Video/reel download | `yt-dlp` 2026.11.23 with `yt-dlp-ejs` and a JavaScript runtime (`node`) for YouTube | Instagram returns no media without a logged-in cookies file (tested 2026-12-03, D3) |
| Audio/frames | PyAV 18.1.1 (bundles FFmpeg libraries) | No system ffmpeg needed; single-file formats are downloaded so nothing is merged |
| Speech to text | `faster-whisper` 1.2.1, model `small`, int8, CPU (D8, measured) | 57 s of audio in 9.2 s on the setup PC |
| OCR (on-screen text, screenshots) | RapidOCR 3.10.0 (ONNX, pip) (D7) | Tesseract not compared: needs a system install |
| PDF | `pypdf` (fallback `pdfplumber`) | |
| GitHub | GitHub REST API (README, description, topics) | Unauthenticated rate limit is low; use a token [OPEN] |
| Text embeddings | `fastembed` 0.9.1 with `ibm-granite/granite-embedding-small-english-r2` (384 dims) | Local, free, CPU; chosen in ADR 0008 (loaded and timed on 2026-12-03) |
| Image embeddings | `fastembed` 0.9.1 with `google/siglip2-base-patch16-224` image + text towers (768 dims) | Text→image search; chosen in ADR 0008 (loaded and timed on 2026-12-03) |
| Keyword search | Qdrant BM25 scoring on a full-text payload index (Qdrant ≥ 1.20); fallback fastembed `Qdrant/bm25` sparse vectors | No extra model (ADR 0008) |
| 2D layout | `umap-learn` | |
| Clustering | `hdbscan` via scikit-learn (`sklearn.cluster.HDBSCAN`) | |
| Cluster naming | c-TF-IDF keywords; LLM name if provider configured | |
| LLM (summary, structured card, image description, answers) | [OPEN] provider | Feature-flagged: everything else works without it |

## 4. Data and infrastructure

| Area | Choice | Reason |
|------|--------|--------|
| Database | Neon Postgres (app data and all extracted text) | Team decision (ADR 0002) |
| Vector database | Qdrant: Qdrant Cloud free cluster for the hackathon, Docker as fallback (server 1.20.3 latest on 2026-12-03) | Vector search is the core feature; filter-aware HNSW, tenant index, built-in dense + BM25 fusion (ADR 0007) |
| Auth | Neon Auth (managed, built on Better Auth) [VERIFY client SDK support for Swift/Kotlin] | Included with Neon |
| File storage | Neon object storage [VERIFY availability on the team's plan]; fallback Cloudflare R2 / any S3 | Images, frames, PDFs, md files |
| Live updates | Server-Sent Events from Rust API | One-way updates are enough |
| Build | Bazel (Bzlmod) | Team decision |
| Hosting | [OPEN] | See 15-open-decisions.md |

## 5. AI coding tools integrated

| Tool | Integration | Config location |
|------|-------------|-----------------|
| OpenCode | Remote MCP server by URL with Authorization header | `opencode.json` (`mcp` in V1, `mcp.servers` in V2) [VERIFY version] |
| Kiro | MCP server in `mcp.json`; rule in steering file | `.kiro/settings/mcp.json`, `.kiro/steering/*.md` |

## 6. Rejected alternatives (summary — details in adr/)

| Rejected | Why |
|----------|-----|
| Expo / React Native | Team chose native iOS + Android |
| Supabase | Team chose Neon |
| pgvector (vectors inside Neon) | Works at our scale, but the team chose a dedicated vector database; see ADR 0007 for the comparison |
| Larger embedding models (Qwen3-Embedding, EmbeddingGemma 2) | Too slow on CPU or not yet tested; see ADR 0008 |
| Rust for content processing | Key tools (yt-dlp, trafilatura, UMAP) are Python |
| Message broker (Redis, RabbitMQ) | Not needed at team scale; Postgres queue is enough |
| Server-side scraping of X/Reddit via official APIs | X API is pay-per-read; Reddit blocked unauthenticated JSON in 2026 [VERIFY] |
