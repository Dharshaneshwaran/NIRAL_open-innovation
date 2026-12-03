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
| DB access | sqlx (Postgres) + `pgvector` crate | Compile-time checked SQL, vector type |
| JWT | `jsonwebtoken` crate + JWKS fetch/cache | Verify Neon Auth tokens [VERIFY JWKS URL] |
| MCP | `rmcp` (official Rust MCP SDK), Streamable HTTP server transport | Official SDK; note: listed as Tier 3 maturity [VERIFY]. Fallback: Python MCP SDK in the worker process |
| OpenAPI | `utoipa` to generate `openapi.json` from handlers [OPEN] or hand-written `api/openapi.yaml` | Single contract for Swift/Kotlin/TS |
| Worker language | Python | yt-dlp, Whisper, trafilatura, UMAP are Python tools |
| Worker structure | Plain asyncio loop + small FastAPI app for `/internal/embed` | Simple |
| Python packaging | `uv` lock file, consumed by `rules_python` (`pip.parse`) | Reproducible |

## 3. Content processing (worker)

| Task | Tool | Notes |
|------|------|-------|
| URL normalise / redirects | `httpx` | Follow redirects, strip tracking params |
| Article/docs text | `trafilatura` | Fallback `readability-lxml` |
| HTML metadata | `extruct` or BeautifulSoup for OpenGraph / JSON-LD | |
| Video/reel download | `yt-dlp` | Instagram requires logged-in cookies [VERIFY] |
| Audio/frames | `ffmpeg` (system binary) | Must be on the worker host |
| Speech to text | `faster-whisper` (model size [OPEN]: `small` default) | CPU OK for short clips |
| OCR (on-screen text, screenshots) | [OPEN] RapidOCR (ONNX, pip) or Tesseract | Test both on 10 screenshots, keep the better one |
| PDF | `pypdf` (fallback `pdfplumber`) | |
| GitHub | GitHub REST API (README, description, topics) | Unauthenticated rate limit is low; use a token [OPEN] |
| Text embeddings | `fastembed` with `BAAI/bge-small-en-v1.5` (384 dims) [VERIFY model availability] | Local, free |
| Image embeddings | `fastembed` CLIP ViT-B/32 image + text models (512 dims) [VERIFY model names] | Text→image search |
| 2D layout | `umap-learn` | |
| Clustering | `hdbscan` via scikit-learn (`sklearn.cluster.HDBSCAN`) | |
| Cluster naming | c-TF-IDF keywords; LLM name if provider configured | |
| LLM (summary, structured card, image description, answers) | [OPEN] provider | Feature-flagged: everything else works without it |

## 4. Data and infrastructure

| Area | Choice | Reason |
|------|--------|--------|
| Database | Neon Postgres + `pgvector` | Team decision; vectors next to relational data |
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
| Rust for content processing | Key tools (yt-dlp, trafilatura, UMAP) are Python |
| Message broker (Redis, RabbitMQ) | Not needed at team scale; Postgres queue is enough |
| Server-side scraping of X/Reddit via official APIs | X API is pay-per-read; Reddit blocked unauthenticated JSON in 2026 [VERIFY] |
