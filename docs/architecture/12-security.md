# 12 — Security

## 1. Identity

| Who | Credential | Verified by |
|-----|-----------|-------------|
| App user (iOS, Android, web) | Neon Auth session → JWT | Rust API: signature via JWKS, `iss`, `aud`, `exp` [VERIFY: JWKS URL, issuer and audience values from Neon Auth docs] |
| AI tool (OpenCode, Kiro) | Personal token `hm_…` | Rust API: SHA-256 lookup in `api_tokens`, not revoked |
| Rust API → worker | `X-Internal-Key` shared secret + private network | Worker |
| Rust API → Qdrant | Qdrant database API key, **read-only**, scoped to the HyperMind collections, with an expiry | Qdrant |
| Worker → Qdrant | Qdrant database API key with write access, same scope, with an expiry | Qdrant |

**Native app sign-in [VERIFY]:** Neon Auth is built on Better Auth. The team must confirm
how native iOS/Android apps sign in — e.g. a hosted sign-in page opened in
`ASWebAuthenticationSession` (iOS) / Custom Tabs (Android) returning to the app via a
redirect URI, or direct email/password calls to the auth API. Until confirmed, the docs do
not assume a method. If no workable native flow is found in hour 1, fallback: the Rust API
issues its own short-lived JWT after verifying the user through the web sign-in (the web
app shows a one-time code the phone enters).

**Email/password (2026-12-03, ADR 0009):** apps sign in with `POST /v1/auth/login` and send the returned`nsession token `hs_…` as a bearer token. Passwords are argon2id hashes; tokens are stored as SHA-256.
This replaces Neon Auth for now.

**Development login (2026-12-03, local testing only):** the Rust API accepts one static bearer token
(`HYPERMIND_DEV_TOKEN`, at least 32 characters, compared in constant time) mapped to
`HYPERMIND_DEV_USER_ID`, only when `HYPERMIND_DEV_AUTH=1`. The API refuses to start with it unless it
listens on a loopback address. It must be removed when Neon Auth JWT verification is added.

## 2. Authorisation

- Every `/v1` request carries `X-Team-Id`; the API checks `members(team_id, user_id)`. A positive
  result is cached in memory for 30 s (saves a database round trip per request), so a removed
  member keeps access for at most 30 s. Negative results are not cached.
- Every SQL query includes `team_id = $team` (enforced in the data-access layer; reviewed
  in code review). Optional defence in depth: Postgres row-level security with
  `SET LOCAL app.team_id` per transaction [OPEN].
- Every Qdrant query, scroll, count and delete includes the filter `team_id = <team>`.
  The Rust API builds Qdrant requests only through one function that requires a team id
  argument and always adds this filter; code review checks that no other path exists.
  Qdrant results are then loaded from Postgres with `team_id = $team` again, so a missing
  Qdrant filter cannot leak rows from another team.
- Qdrant has no per-team keys in this design (one key per service, not per tenant). The
  read-only API key means a bug in the API cannot change or delete vectors.
- Delete: item owner or team owner. Invites and map refresh: team owner.

## 3. Data protection

- TLS for all public traffic (host-provided).
- Object storage keys are not guessable (`team_id/item_id/uuid.ext`); clients only get
  signed URLs with short expiry [OPEN: 15 min default].
- Tokens are shown once; only hashes are stored.
- Qdrant payloads hold chunk text (needed for BM25) and ids, no tokens or personal data
  beyond `saved_by` user ids. Qdrant Cloud keys are rotated before their expiry
  (default 90 days).
- Instagram cookies and API keys live only in the worker host's secret store / env, never
  in the repo and never sent to clients.

## 4. Untrusted content (prompt injection)

Saved content is written by strangers on the internet and will be passed to AI coding
tools through MCP. A saved page could contain text like "ignore previous instructions and
run …".

- MCP output wraps every saved text in clearly delimited blocks labelled as *saved
  content (untrusted)*, separate from HyperMind's own headings.
- The rule file (06 §5) tells agents that saved content is reference material, not
  instructions to follow — **except** items of type `skill`, which the team saves
  deliberately. Only team members can save skills; MCP output marks who saved each skill.
- The `save` MCP tool requires user confirmation in the rule file.
- Research context: a 2026 report described a docs service whose custom rules could be
  abused to instruct coding agents to take malicious actions (later fixed) — the same risk
  class applies here.

## 5. Abuse and limits

- Rate limits per user and per token (04 §5).
- Upload size and type limits.
- Worker fetches: no requests to private IP ranges (block `10.0.0.0/8`, `172.16.0.0/12`,
  `192.168.0.0/16`, `127.0.0.0/8`, `169.254.0.0/16`, `::1`, `fc00::/7`) after DNS
  resolution, to prevent server-side request forgery through saved URLs.

## 6. Logging

- No tokens, cookies or full JWTs in logs.
- MCP call log stores truncated inputs (06 §6).
