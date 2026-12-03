# 06 — MCP Server and AI Coding Agents

## 1. Purpose

AI coding tools (OpenCode, Kiro) MUST look up the team's saved knowledge before writing
code, instead of relying on training data. HyperMind provides this through an MCP server
inside the Rust API, at `https://<api-host>/mcp`, using the MCP Streamable HTTP
transport.

Implementation: `rmcp` (official Rust SDK), server feature `transport-streamable-http-server`
[VERIFY exact feature name and API at the pinned version]. The SDK is listed as Tier 3
maturity [VERIFY meaning]. **Fallback:** if `rmcp` blocks progress for more than 1 hour,
implement the same tools with the official Python MCP SDK as a separate process that
calls the Rust API's REST endpoints. Tool names and outputs MUST stay identical.

**Implementation status (2026-12-03):** implemented in `services/api/src/mcp.rs` with `rmcp` 3.12.1
(features `server`, `macros`, `schemars`, `transport-streamable-http-server`), stateless JSON responses.
All seven tools below exist (`search` is the tool name for general search). Host-header validation is
rmcp's default (loopback only, DNS-rebinding protection); a public host must be added when D2 is decided.
Verified end to end with the official MCP Python SDK (`mcp` 2.3.0): initialize, tools/list, every tool,
skill returned as `trust="team-skill"`, docs as `trust="untrusted"`, missing libraries listed under
"Nothing found for", saved text cannot close its block early, revoked/random tokens 401, foreign
`Host` 403, calls logged in `mcp_calls`. Saved text and web metadata are wrapped or stripped of markup
(12 section 4). Rate limit: 120 calls per token per minute (in memory). Client configs and the rule
file are in `tools/agent-config/`. Skills can be saved as text with `type_hint: "skill"` until uploads exist.

**Relevance (2026-12-03):** MCP searches keep only dense matches with cosine similarity >= 0.78 (measured on team root: relevant docs 0.86-0.91, unrelated articles about 0.77). References use meaning only (no keyword prefetch) and keep hits within half of the best fused score; docs and skills keep keyword search. Docs found for several libraries are shown once. Tune with V28.

**Doc sections (2026-12-03):** `ground` and `find_docs` return the whole section under the matched heading (up to 3,500 characters, overlap removed), with code blocks; a match on the title/tags chunk shows the page's first section. The brief tells the agent to call `get_item` for the whole page and to check versions against what the project installs, because saved docs can be older than the tools. The worker keeps code blocks: it swaps each code widget for a marker before trafilatura and restores the code afterwards (fenced in docs).

## 2. Authentication

- Each member creates a personal token in the web app (`POST /v1/tokens`), e.g. named
  "OpenCode laptop". Format `hm_<random 32+ chars>`. Only its SHA-256 is stored.
- The tool sends `Authorization: Bearer hm_…`. The token decides the user and team.
- Revoking a token takes effect on the next request.

## 3. Tools

All tools return text content (Markdown) that is readable by the model, plus the same data
as structured JSON where the SDK supports structured output. Every returned item includes
`item_id`, `title`, `type`, `source_url` (if any), `saved_by`, `saved_at`, and
`extraction_status`, so the agent can cite sources and see when content is partial.

### 3.1 `ground` — call this first

| Field | Value |
|-------|-------|
| Purpose | One call that gathers everything relevant for a coding task |
| Input | `task` (string, required): the user's request in plain words. `libraries` (string[], optional): e.g. `["next.js","tailwind"]`. `max_tokens` (int, optional, default 6000): size budget for the response |
| Behaviour | Runs `find_skill(task)`, `find_docs` for each library (libraries detected from `task` if not given), and `find_references(task)`. Trims to the budget: skill first, then docs, then references |
| Output | A brief with sections: **Skill to follow**, **Documentation (saved by your team)**, **References**, **Nothing found for** (explicit list of what was searched and not found), **Sources** |

Example output (shortened):

```markdown
## Skill to follow
### ponytail.md (skill, saved by Asha on 2026-11-28) — item 7c1e…
<full skill text>

## Documentation (saved by your team)
### Next.js — Installation > Manual installation (docs, saved 2026-12-01) — https://nextjs.org/docs/...
<section text with code blocks>

## References
- Dark coming-soon page with countdown (ui_reference, partial) — item 91ab… — image: <signed url>
  Design card: layout: centered hero; colors: #0B0B0F, #E5E5E5 …

## Nothing found for
- "tailwind" docs: no saved documentation matched.

## Sources
- 7c1e… ponytail.md
- 4d22… https://nextjs.org/docs/...
```

The "Nothing found for" section is required: it tells the agent where it has no team
knowledge, so it can say so instead of silently guessing.

### 3.2 `find_skill`

| Input | `task` (string), `limit` (int, default 1, max 3) |
|-------|------|
| Search | Items of type `skill`: hybrid search over `skill_section` chunks, ranked per item |
| Output | Full markdown of the best skill file(s) with title, item id, saved by/at, and a match score |

### 3.3 `find_docs`

| Input | `library` (string, optional), `topic` (string, required), `limit` (int, default 5) |
|-------|------|
| Search | Items of type `docs` (and `article` if `include_articles=true`), `doc_section` chunks; `library` matched against title, domain and tags |
| Output | Matching sections with heading path, text, code blocks, source URL and "saved on" date |

### 3.4 `find_references`

| Input | `query` (string), `types` (optional, default `["ui_reference","reel","social_post"]`), `limit` (default 8) |
|-------|------|
| Search | Hybrid text search (dense + BM25 in Qdrant) + SigLIP 2 image search, merged with RRF |
| Output | Items with summary, design card if present, OCR text excerpt, image URLs (signed, short expiry), timestamps for reels |

### 3.5 `search`

General search over everything. Inputs mirror `GET /v1/search` (`q`, `types`, `limit`).

### 3.6 `get_item`

Input `item_id`. Returns the full detail form (all chunks, card, images).

### 3.7 `save`

Input `url` or `text`, optional `note`, `tags`, `type_hint`. Lets the agent save something
it found (e.g. a docs page the developer approved). Returns the new item id. Agents SHOULD
ask the user before calling it.

## 4. Client configuration

### 4.1 OpenCode

OpenCode supports remote MCP servers by URL. The config shape differs between OpenCode V1
(servers directly under `mcp`) and V2 (servers under `mcp.servers`) [VERIFY which version
each member runs]. V1 example for `opencode.json` in the project root:

```json
{
  "$schema": "https://opencode.ai/config.json",
  "mcp": {
    "hypermind": {
      "type": "remote",
      "url": "https://<api-host>/mcp",
      "enabled": true,
      "oauth": false,
      "headers": { "Authorization": "Bearer {env:HYPERMIND_TOKEN}" }
    }
  }
}
```

[VERIFY] the environment-variable syntax and the `oauth: false` field against the current
OpenCode docs (https://opencode.ai/docs/mcp-servers). Never commit the token itself.

### 4.2 Kiro

Workspace file `.kiro/settings/mcp.json` (or global `~/.kiro/settings/mcp.json`).
Kiro supports `${VARIABLE_NAME}` references in this file:

```json
{
  "mcpServers": {
    "hypermind": {
      "url": "https://<api-host>/mcp",
      "headers": { "Authorization": "Bearer ${HYPERMIND_TOKEN}" }
    }
  }
}
```

[VERIFY] the exact field names for a remote server in Kiro's MCP configuration
(https://kiro.dev/docs/mcp/configuration/).

## 5. Rule files (make the agent call `ground` first)

The same rule text is placed in each tool's instruction file:

| Tool | File |
|------|------|
| Kiro | `.kiro/steering/hypermind.md` (steering files are Markdown instructions) |
| OpenCode | `AGENTS.md` in the project root [VERIFY that OpenCode reads `AGENTS.md`; check its rules docs] |

Rule text:

```markdown
# HyperMind grounding rule

Before writing or changing code, call the HyperMind MCP tool `ground` with the user's
task and the libraries involved.

- If `ground` returns a skill, follow it.
- If it returns documentation, use those steps and versions instead of your own memory.
- If it lists something under "Nothing found for", say so to the user before relying on
  your own knowledge for that part.
- At the end of your answer, list the HyperMind sources you used (item ids and titles).
- Do not call `save` without asking the user.
```

Agents can still ignore instructions. The demo measures whether `ground` was called (the
API logs every MCP call with token and tool name) and shows the log.

## 6. Logging

Every MCP call is logged: time, token id, user, tool, input (truncated to 500 chars),
number of items returned, latency. Shown in the web app under "AI tool activity" (optional
screen) and used in the demo.
