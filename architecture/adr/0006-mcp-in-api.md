# ADR 0006 — MCP server inside the Rust API, with a `ground` tool

- **Status:** Accepted (2026-12-03)

## Context

AI coding tools (OpenCode, Kiro) should consult the team's saved knowledge before writing
code. Both support remote MCP servers over HTTP. Agents may skip optional tools, and many
small tools increase the chance of the agent picking the wrong one.

## Decision

- Host the MCP server in the Rust API at `/mcp` (Streamable HTTP), authenticated with
  personal `hm_` tokens.
- Provide one primary tool, `ground(task)`, that returns skill + docs + references +
  an explicit "Nothing found for" list; keep specific tools (`find_skill`, `find_docs`,
  `find_references`, `search`, `get_item`, `save`) for follow-up calls.
- Ship rule files (Kiro steering, OpenCode `AGENTS.md`) instructing agents to call
  `ground` first and cite sources.
- Log every MCP call so the team can see whether agents actually used it.

## Consequences

- Positive: one URL for the whole team; same search logic as the apps; measurable usage.
- Negative: depends on `rmcp` maturity; fallback to the Python MCP SDK documented.
- Saved content is untrusted input to agents; see 12-security.md §4.
