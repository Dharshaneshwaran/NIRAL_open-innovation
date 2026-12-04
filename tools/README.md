# tools

Scripts: migrate, seed demo data, export openapi (docs/architecture/11-repo-and-bazel.md section 1). Scripts are TypeScript run with bun.

| Script | Command (repo root) | What |
|---|---|---|
| `agent-config/` | see its README | Kiro and OpenCode MCP configs and the grounding rule file |
| `create-user.ts` | `HM_PASSWORD=… bun --env-file=.env tools/create-user.ts <email> "<name>" [--team "<team>"]` | Creates an account (or resets its password) and optionally a team with it as owner (ADR 0009) |
| `dev-windows.ps1` | `powershell -ExecutionPolicy Bypass -File tools\dev-windows.ps1` | Starts worker, API and web in three windows with console QuickEdit off (clicking a console window otherwise pauses the program) |
| `migrate.ts` | `bun --env-file=.env tools/migrate.ts [--dry-run]` | Applies `db/migrations/*.sql` in order, one transaction each, recorded in `schema_migrations` with a SHA-256 (an edited applied file is an error) |

`bun run dev` (repo root) starts worker, API and web together (tools/dev.ts); Ctrl+C stops all three.
