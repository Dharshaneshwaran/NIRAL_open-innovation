# services/worker

Python worker: job loop, extractors, embeddings (ADR 0008), writes to Neon and Qdrant (ADR 0007), map job and the internal embed server (role D). Spec: [05-ingestion.md](../../docs/05-ingestion.md).

Endpoints: `GET /healthz` (model ids) and `POST /internal/embed` (04 section 4): body `{"texts": [...], "kinds": ["text", "image_text"]}` (max 64 texts, 2,000 characters each), header `X-Internal-Key`. Returns L2-normalised vectors (384-d granite, 768-d SigLIP 2 text) and the model ids; wrong key 401, bad input 422. Models load once at startup (ADR 0008). Measured 2026-12-03 on the setup PC (CPU): 39 ms median HTTP round trip for one query, both kinds. Pinned (PyPI, 2026-12-03): fastapi 0.165.0, uvicorn 0.55.0, fastembed 0.9.1, qdrant-client 1.20.0. Python 3.11 (decision D17); `>=3.11,<3.15` is allowed because onnxruntime 1.32.0 ships wheels for 3.11-3.14 only.

```sh
uv sync
uv run pytest                          # fast tests; HYPERMIND_MODEL_TESTS=1 also loads the real models
uv run --env-file ../../.env hypermind-worker   # 127.0.0.1:8081; needs INTERNAL_KEY (and PYTHONUTF8=1 on Windows)
uv export --format requirements-txt --no-dev --no-emit-project -o requirements.lock   # after any dependency change
```

Qdrant setup (idempotent, creates collections + payload indexes from doc 03 section 4 and records them in Neon `vector_indexes`):

```sh
uv run --env-file ../../.env python -m hypermind_worker.qdrant_setup
```

Bazel: `bazel test //services/worker:worker_test` (Linux/macOS; skipped on native Windows, 15-open-decisions V15).

## Reels and videos

See docs/05-ingestion.md (top) for what is implemented and tested. Env: ``WHISPER_MODEL`` (default ``small``), ``WHISPER_CACHE`` (model folder, about 0.5 GB for small), ``YTDLP_JS_RUNTIME`` (default `
ode``), ``INSTAGRAM_COOKIES_FILE`` (Netscape cookies.txt of a logged-in account; without it Instagram reels are saved as partial).

## Job loop (05-ingestion.md)

Started with the HTTP app (disable with `WORKER_JOBS=0`). Polls Neon every 2 s, claims one queued item with `FOR UPDATE SKIP LOCKED`, then:
normalise URL -> classify (stage 1 rules, then og:type / JSON-LD / word count) -> fetch (15 s, 5 MB, max 5 redirects, every hop checked against private IP ranges) -> trafilatura extract -> chunk (~1,600 chars on paragraphs with 1-paragraph overlap; docs split by h1-h3 with heading path) -> granite vectors -> Neon `chunks` -> Qdrant `chunks_v1` + `items_v1` (old points of the item deleted first) -> `ready` + `item.updated` event.

Supported now: `article`, `docs`, `page` links and text items. Other types (reel, video, social_post, repo, document, uploads) are marked `failed` with a clear message until their extractors exist. Retries: network/5xx errors up to 3 attempts with 30 s / 2 min backoff; blocked addresses and 4xx fail at once.

Verified 2026-12-03 against Neon + Qdrant with real URLs: a Next.js docs page (16 chunks) and a Wikipedia article (10 chunks) became `ready` and were found by hybrid search; a reel URL and `127.0.0.1` were rejected; another team's filter saw 0 points; test data deleted afterwards.
