# 05 — Ingestion Pipeline (Python worker)

## 1. Job lifecycle

```
queued ──claim──► processing ──success──► ready   (extraction_status = full | partial)
                      │
                      └─error──► queued again (attempts < 3) ──► failed (attempts = 3)
```

Each stage writes progress to logs; only the final state and a user-safe `error` go to the
database. Each finished job writes an `events` row (`item.updated`).

Neon and Qdrant are written in this order: Postgres rows (chunks, images, item fields),
then Qdrant points, then `items.indexed_at` and `status = 'ready'`. If the Qdrant write
fails, the job fails like any other error and is retried; a retry first deletes the item's
existing points (filter `item_id`), so points are never duplicated. Only `ready` items
have points (03 section 4).

Pipeline per item:

```
normalise → classify → extract (type-specific) → build map document
→ chunk → (optional) LLM card + summary → store rows in Neon → embed chunks / images / item
→ write points to Qdrant (03 section 4) → set indexed_at, status ready → event
```

**Reels and videos (2026-12-03):** `services/worker/src/hypermind_worker/media.py` implements 4.4 and 4.5 with yt-dlp 2026.11.23 (JavaScript runtime `node` for YouTube, per the yt-dlp README), faster-whisper 1.2.1 (`small`, int8, CPU, VAD on; segments with no_speech_prob > 0.6 and avg_logprob < -1.0 are dropped, which are Whisper's own defaults), PyAV 18.1.1 for frames (it bundles FFmpeg libraries, so no system ffmpeg is needed) and RapidOCR 3.10.0. Videos use one subtitle language (asking for many caused HTTP 429) and fall back to Whisper. Reels: Whisper + 4 frames (1 s, 25/50/75 %) with OCR and SigLIP 2 vectors in `images_v1`; frames have no stored file until object storage exists (migration 0004). Instagram `/p/` links are tried as reels. Without `INSTAGRAM_COOKIES_FILE` Instagram returns no media, so the item is `partial` with "Instagram needs a login…". Verified with a 19 s YouTube video (subtitles), the same clip as a Short (Whisper + frames) and an Instagram reel without cookies; spoken words were found by search with a timestamp.

**Implementation status (2026-12-03):** `services/worker` implements sections 2-5 for `article`,
`docs` and `page` links and text items. Other types are marked `failed` with a user-safe message
until their extractors are built. The worker's `User-Agent` includes the repository URL as contact
information (Wikipedia returned 403 without it).

## 2. URL normalisation

1. Trim whitespace. If the shared text contains a URL but no `url` was sent, take the
   first `http(s)` URL from the text.
2. Follow redirects with `httpx` (max 5, timeout 10 s) for known short-link hosts
   (`t.co`, `bit.ly`, `youtu.be`, `lnkd.in`, `vm.tiktok.com`, …) and when the final URL
   is unknown. Platforms that block bots: do **not** follow; keep the shared URL.
3. Lowercase scheme and host; remove `www.`; remove fragment.
4. Remove tracking query parameters: `utm_*`, `igsh`, `igshid`, `si`, `fbclid`, `gclid`,
   `ref`, `ref_src`, `s` (X), `t` (X), `share_id`, `mibextid`.
5. Remove trailing slash except for the root path.
6. `url_hash = sha256(url_normalized)`.

## 3. Classification (cheapest first, stop at first confident answer)

### Stage 0 — upload content type

| Upload content type | Type |
|---------------------|------|
| `text/markdown`, `.md` file | `skill` if `type_hint = skill` or the file looks like a skill (see below), else `document` |
| `image/*` | `ui_reference` (user can change) |
| `application/pdf` | `document` |

"Looks like a skill": markdown with a top-level heading and imperative sections. Because
skill file formats vary between teams, **the client SHOULD send `type_hint: "skill"`**
when the user saves a skill. [OPEN: obtain the team's real skill files (`ponytail.md`,
`hairlineskill.md`) and define the detection rule from them.]

### Stage 1 — URL pattern rules (no network)

| Pattern (after normalisation) | Type |
|-------------------------------|------|
| `instagram.com/reel/…`, `instagram.com/reels/…`, `instagram.com/tv/…` | `reel` |
| `instagram.com/p/…` | `social_post` (becomes `reel` if extraction finds a video) |
| `tiktok.com/@…/video/…` | `reel` |
| `youtube.com/shorts/…` | `reel` |
| `youtube.com/watch?v=…`, `youtu.be/…` | `video` |
| `x.com/…/status/…`, `twitter.com/…/status/…` | `social_post` |
| `threads.net/@…/post/…`, `threads.com/@…/post/…` | `social_post` |
| `reddit.com/r/…/comments/…` | `social_post` |
| `linkedin.com/posts/…`, `linkedin.com/feed/update/…` | `social_post` |
| `github.com/<owner>/<repo>` (exactly two path parts) | `repo` |
| `dev.to/<user>/<slug>`, `medium.com/…`, `*.substack.com/p/…` | `article` |
| Path ends with `.pdf` | `document` |
| Host in docs allow-list (e.g. `nextjs.org/docs`, `react.dev`, `docs.*`, `developer.*`, `*.readthedocs.io`) or path contains `/docs/` | `docs` |

The docs allow-list is a config file (`services/worker/src/hypermind_worker/docs_hosts.txt`) so the team
can extend it without code changes.

### Stage 2 — fetch and inspect (unknown hosts only)

1. `GET` with timeout 15 s, max 5 MB, a normal browser-like `Accept` header and an honest
   `User-Agent` naming HyperMind.
2. `Content-Type`: `application/pdf` → `document`; `image/*` → `ui_reference`;
   `video/*` → `video`.
3. HTML: read `og:type` and JSON-LD `@type`:
   - `article`, `Article`, `NewsArticle`, `BlogPosting`, `TechArticle` → `article`
     (`TechArticle` on a docs-like host → `docs`)
   - `video.*`, `VideoObject` → `video`
4. Run `trafilatura`; ≥ 300 words of main text → `article`; otherwise `page`.

### Stage 3 — LLM fallback (only if a provider is configured)

Send title + description + first 500 characters; the model must answer with one label
from the fixed `item_type` list. Disabled when no provider is configured; the item stays
`page`.

## 4. Extractors

Each extractor returns: `title`, `author?`, `published_at?`, `text_parts[]` (each with
kind, heading?, content, start_ms?, end_ms?), `images[]`, `duration_ms?`,
`extraction_status`, and a user-safe `error?`.

### 4.1 `article`
- `trafilatura` main text with `include_comments=False`, `include_tables=True`; fallback
  `readability-lxml`.
- Metadata from trafilatura, then OpenGraph/JSON-LD.
- Lead image (`og:image`) downloaded as thumbnail.
- `full` if main text ≥ 150 words, else `partial`.

### 4.2 `docs`
- Same fetch as article but keep structure: split on `h1`–`h3`, keep code blocks verbatim
  (fenced) inside the section content.
- `heading` = heading path, e.g. `Installation > Manual installation`.
- Store the page URL and the time fetched; docs can change, so the MCP output shows
  "saved on <date>".

### 4.3 `skill`
- Read the markdown file. Split by headings into `skill_section` chunks; also keep the
  whole file as one item-level text (MCP `find_skill` returns the full file).
- `title` = first `#` heading or filename.
- Always `full` if the file is readable UTF-8.

### 4.4 `reel` (Instagram, TikTok, YouTube Shorts)
1. `yt-dlp` metadata + download (max 10 minutes, max 200 MB). Instagram MUST be called with
   a cookies file from a logged-in account [VERIFY; OPEN: whose account].
2. Caption/description → `caption` chunk.
3. `ffmpeg` → 16 kHz mono WAV → `faster-whisper` → `transcript` chunks of ~30 s with
   `start_ms`/`end_ms`. Language auto-detected.
4. `ffmpeg` → frames at 1 s, 25 %, 50 %, 75 % of duration (max 5) → stored as `frame`
   images → OCR → `ocr` chunks (deduplicated) → SigLIP 2 image vectors.
5. First frame or platform thumbnail → `thumbnail`.
6. `extraction_status`:
   - `full`: transcript or OCR text obtained, and caption obtained.
   - `partial`: download failed but metadata/caption obtained (or only the shared text).
   - `failed`: nothing beyond the URL.
- Silent reels / music-only reels: transcript will be empty or nonsense. Discard the
  transcript if Whisper's average log-probability is below a threshold [OPEN: tune on
  real reels]; rely on OCR + caption.

### 4.5 `video` (YouTube)
- Subtitles via `yt-dlp --write-subs --write-auto-subs --skip-download` (preferred
  language from video metadata). Whisper only if no subtitles exist and duration ≤ 20 min.
- Chunks of ~60 s with timestamps.

### 4.6 `social_post` (X, Threads, Reddit, LinkedIn, Instagram posts)
Server-side access to these platforms is restricted (facts gathered during research, all
[VERIFY]):
- X API is pay-per-read; post pages require JavaScript.
- Reddit blocked unauthenticated `.json` in 2026; public API access ends March 2027.
- Threads offers an oEmbed endpoint that returns embed HTML for public posts.
- Instagram requires a logged-in session.

Therefore:
1. Use what the phone shares: Android `EXTRA_TEXT` / `EXTRA_SUBJECT` and iOS share items
   often include the post text along with the URL. Stored as `shared_text`.
2. Try OpenGraph tags from a plain fetch (title, description, image). Some platforms
   return useful tags, some do not.
3. Threads: call the oEmbed endpoint to get text.
4. Instagram post: try `yt-dlp` with cookies (handles carousels and videos); if a video is
   found, switch type to `reel` and run 4.4.
5. Encourage screenshots: the app's save screen offers "Add screenshot" — screenshots go
   through the `ui_reference` image path (OCR + image vector) and are attached to the same item.
6. `extraction_status` is usually `partial`. This is expected and shown honestly in the UI.

**X and Reddit posts (built 2026-12-03, `services/worker/src/hypermind_worker/social.py`):** both sites block anonymous page fetches from the worker, so the worker uses their public oEmbed endpoints. X (`publish.twitter.com/oembed`) gives the post text, author and date: `full`, or `partial` when the post is only a t.co link. Reddit (`reddit.com/oembed`) gives only title, subreddit and author: always `partial`; the post body needs Reddit's OAuth API with an app the team registers. Deleted posts and 404 fail for good; 429 and 5xx retry.

### 4.7 `ui_reference` (images, screenshots)
- Store original; generate a 512 px thumbnail.
- OCR → `ocr` chunk.
- SigLIP 2 image vector (ADR 0008).
- If an LLM vision provider is configured: description covering layout, components,
  colours, typography, mood → `description` + a `body` chunk. Without a provider the item
  is searchable via OCR text, the user's note and its image vector.

### 4.8 `repo`
- GitHub REST API: description, topics, stars, default branch README (rendered to text,
  split by headings). Token [OPEN] to avoid low unauthenticated limits.
- Built 2026-12-03 (`services/worker/src/hypermind_worker/github.py`): repo facts become one `body`
  chunk, README sections become `doc_section` chunks (badges, images and HTML tags removed). No
  README gives `partial`. 404 is permanent; rate limit and 5xx retry. `GITHUB_TOKEN` is optional (D15).

### 4.9 `document` (PDF)
- `pypdf` text per page → chunks; pages with no text layer → render to image → OCR
  (max 20 pages).

### 4.10 `page`
- Title, description, trafilatura text if any. `partial` when text < 150 words.

## 5. Chunking rules

| Source | Chunk size | Overlap |
|--------|-----------|---------|
| Article / page / PDF body | ~400 tokens (≈ 1,600 chars), split on paragraph boundaries | 1 paragraph |
| Docs / skill | One chunk per section; sections > 400 tokens split on paragraphs; heading path repeated | none |
| Transcript | ~30 s (reel) / ~60 s (video) windows | 5 s |
| OCR | One chunk per image (merged if < 50 chars) | none |
| Caption / shared text / note | One chunk each | none |

A `metadata` chunk is always added: `title + source_domain + author + tags + note`, so an
item is findable even when extraction is partial.

## 6. Structured cards (optional, needs LLM provider)

After extraction, one LLM call turns the item into a type-specific card stored in
`items.card` (JSON, validated against a schema; invalid output is discarded):

| `card.kind` | Fields | Typical source |
|-------------|--------|----------------|
| `tool_list` | `tools: [{name, url?, what_for}]` | "5 AI tools" reels |
| `recipe` | `ingredients[]`, `steps[]` | Recipe reels |
| `steps` | `steps: [{text, command?}]` | Tutorials, docs |
| `key_points` | `points[]` | Articles, threads |
| `design` | `layout`, `components[]`, `colors[]`, `typography`, `mood` | UI references |
| `none` | — | When nothing fits |

The card prompt MUST say: use only the extracted content; leave fields empty rather than
invent. The card is shown in apps and included in MCP results with a "generated" label.

## 7. Error handling and limits

| Limit | Value |
|-------|-------|
| HTTP fetch timeout | 15 s |
| Max HTML size | 5 MB |
| Max video duration | 10 min (reel), 20 min transcription cap (video) |
| Max download | 200 MB |
| Max PDF pages | 200 text / 20 OCR |
| Retries | 3 attempts, backoff 30 s, 2 min |
| Worker concurrency | [OPEN] default 2 jobs in parallel |

User-safe error messages (examples): "Instagram needs a login to read this reel — saved the
link and caption only", "Page could not be reached", "File type not supported".

## 8. Compliance note

Downloading content from platforms may conflict with their terms of service. For the
hackathon, only the team's own saves are processed, at low volume. [OPEN: check the
hackathon's rules on scraping.]
