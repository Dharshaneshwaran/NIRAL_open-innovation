# tools

Scripts: migrate, seed demo data, export openapi (docs/architecture/11-repo-and-bazel.md section 1). Scripts are TypeScript run with bun.

| Script | Command (repo root) | What |
|---|---|---|
| `migrate.ts` | `bun --env-file=.env tools/migrate.ts [--dry-run]` | Applies `db/migrations/*.sql` in order, one transaction each, recorded in `schema_migrations` with a SHA-256 (an edited applied file is an error) |
