# ADR 0009 — Email/password accounts in the Rust API (instead of Neon Auth, for now)

- **Status:** Accepted (2026-12-03). Amends ADR 0002 (accounts) and 12-security.md section 1.

## Context

The phone apps need real sign-in (issues #1, #5). The team chose **email and password**.
Neon Auth (ADR 0002) is still unverified for native apps (V2, V3), and checking it needs
console setup and time the hackathon does not have.

## Decision

- Accounts live in Neon: `users` (email unique case-insensitively, argon2id PHC hash) and
  `sessions` (migration 0005). `members.user_id` holds `users.id`.
- `POST /v1/auth/login {email, password}` returns a session token `hs_` + 43 random
  characters, valid 30 days; only its SHA-256 is stored. `POST /v1/auth/logout` revokes it.
- Same 401 message for unknown email and wrong password; a dummy hash is verified for
  unknown emails so both take the same time. 10 failed attempts per email per 15 minutes
  return 429 (in memory, one API process).
- Accounts are created by the team with `tools/create-user.ts` (password from the
  `HM_PASSWORD` environment variable, never on the command line). There is no public sign-up.
- The development token (loopback only) stays for local testing.

## Consequences

- Positive: one sign-in for web, Android and iOS, fully under our control, no extra service.
- Negative: we own password storage. No password reset, email verification or 2FA yet.
- Neon Auth can replace this later; clients only see `Authorization: Bearer <token>`.
- Measured on the setup PC: login about 1.3 s, mostly Neon round trips plus argon2.