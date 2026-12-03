# 00 — Overview

## 1. One-line description

HyperMind is a shared memory for a team: everything the team saves from their phones
and browsers becomes searchable, visible as a map, and usable by AI coding tools before
they write code.

## 2. The problem (short form)

The full problem statement is in `problem-statement/problem-statement.tex`.

1. **Saved content is scattered and unsearchable.** Team members save reels, posts on
   X / Threads / Reddit / dev.to, articles, docs and UI references across many apps.
   Instagram's Saved section has no search box. The content inside a reel (speech,
   on-screen text) is not searchable anywhere the user controls.
2. **Teams do not share what they save.** One member finds a good UI reference or the
   correct install steps; the other three never see it.
3. **AI coding tools assume instead of checking.** When a developer forgets to paste the
   current docs or the team's skill file (for example `ponytail.md` for "coming soon"
   pages), the AI tool writes code from its own training data, which can be outdated or
   generic ("AI slop").

## 3. What HyperMind does

| Step | What happens | Where |
|------|--------------|-------|
| Save | Share a link, image, screenshot, PDF or `.md` skill file | iOS Share Extension, Android share intent, web app |
| Understand | Detect the type, extract real content (transcript, text, images, doc sections) | Python worker |
| Store | Save content in a shared team space; vectors in a vector database | Neon Postgres (app data, text) + Qdrant (vectors) |
| Browse | Normal library: feed, item page, search, collections | iOS, Android, web |
| Visualize | 2D map of the whole team memory, grouped into named clusters | Web (full), mobile (simple, if time) |
| Ground AI tools | OpenCode / Kiro call HyperMind over MCP before writing code | Rust API (MCP endpoint) |

## 4. Users

| User | Need |
|------|------|
| Team member on phone | Save anything in two taps; find it later |
| Team member at desk | Search, browse the map, curate collections |
| Developer using OpenCode or Kiro | AI tool uses the team's saved docs, skills and references automatically |

The first users are the 4 team members themselves. Their real saved content is the demo
data.

## 5. Content types supported

| Type | Examples | Main content extracted |
|------|----------|------------------------|
| `reel` | Instagram reel, TikTok, YouTube Short | Caption, speech transcript, frames, on-screen text |
| `video` | YouTube video | Title, description, transcript with timestamps |
| `social_post` | X, Threads, Reddit, LinkedIn post | Whatever is reachable: shared text, images, metadata (often partial — see 05) |
| `article` | Blog post, dev.to article, news | Clean main text, title, author, date |
| `docs` | Library documentation page (e.g. Next.js install) | Text split by headings, with code blocks kept |
| `skill` | `ponytail.md`, `hairlineskill.md` | Full markdown, split by headings |
| `ui_reference` | Screenshot or image of a UI | Image embedding, OCR text, optional AI description |
| `repo` | GitHub repository | Description, README, topics |
| `document` | PDF | Text by page |
| `page` | Anything else | Title, description, main text if available |

## 6. Out of scope for the hackathon

- Offline mode on mobile.
- Editing content inside HyperMind (only notes and tags are editable).
- Public sharing outside a team.
- Automatic crawling of whole documentation sites (one page per save only).
- Browser extension (possible later; the web app accepts pasted links).
- Payments, billing, usage limits.

## 7. Success criteria for the hackathon

| # | Criterion | How we check |
|---|-----------|--------------|
| S1 | A link shared from iPhone and from Android appears in the web library for all 4 members | Live demo |
| S2 | A reel becomes searchable by words spoken in it | Search a phrase from the reel |
| S3 | A UI screenshot is found by a text description | Search "dark pricing cards" |
| S4 | The map shows clusters with readable names | Open web map |
| S5 | OpenCode or Kiro calls `ground` and uses a saved doc and skill instead of guessing | Side-by-side demo (14-demo-script.md) |
| S6 | Items that could not be fully extracted are clearly marked as partial or failed | Item page shows status |

## 8. Existing products (researched, not assumed)

Every individual piece exists somewhere; no single product found during research combines
all of them. Details and sources are in the problem statement.

| Piece | Existing examples |
|-------|-------------------|
| Save links/reels, semantic search | Machina, Dissect AI, Feedr, ReelDex, TapFold, Raindrop.io |
| Bookmarks exposed over MCP | Raindrop.io (beta MCP for Pro), community Raindrop MCP servers |
| AI memory over MCP | Supermemory, Mem0, Basic Memory |
| Up-to-date docs for AI tools | Context7 (team spaces, private repos) |
| Design references over MCP | Savee, Refero, Inspo, Memorables |
| Team context for coding agents | ZeroShot (bb CLI), Claude Code plugins |

HyperMind's difference: team capture from phones of messy social content (reels, posts)
plus docs and skill files in one store, turned into grounding context that coding agents
must check, with a visual map.
