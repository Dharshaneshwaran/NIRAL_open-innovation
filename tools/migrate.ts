// Applies db/migrations/*.sql to $DATABASE_URL in file-name order (docs/architecture/03-data-model.md).
// Each file runs in its own transaction and is recorded in schema_migrations with its SHA-256,
// so a file is never applied twice and an edited, already-applied file is reported as an error.
//
// Usage (repo root): bun --env-file=.env tools/migrate.ts [--dry-run]
//   --dry-run  applies pending files inside a transaction and rolls back.
import { SQL } from "bun";
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { createHash } from "node:crypto";

const dir = join(import.meta.dir, "..", "db", "migrations");
const dryRun = process.argv.includes("--dry-run");
const url = process.env.DATABASE_URL;
if (!url) {
  console.error("DATABASE_URL is not set (put it in .env)");
  process.exit(1);
}

const sql = new SQL(url);
const redact = (s: string) => s.replace(/postgres(ql)?:\/\/\S+/g, "<database url>");

try {
  await sql`CREATE TABLE IF NOT EXISTS schema_migrations (
    filename   text PRIMARY KEY,
    sha256     text NOT NULL,
    applied_at timestamptz NOT NULL DEFAULT now()
  )`;
  const applied = new Map<string, string>(
    (await sql`SELECT filename, sha256 FROM schema_migrations`).map((r: { filename: string; sha256: string }) => [r.filename, r.sha256]),
  );

  const files = readdirSync(dir).filter((f) => /^\d{4}_.+\.sql$/.test(f)).sort();
  let pending = 0;
  for (const file of files) {
    const body = readFileSync(join(dir, file), "utf8");
    const hash = createHash("sha256").update(body).digest("hex");
    const prev = applied.get(file);
    if (prev) {
      if (prev !== hash) throw new Error(`${file} was changed after it was applied; add a new migration instead`);
      continue;
    }
    pending++;
    try {
      await sql.begin(async (tx) => {
        await tx.unsafe(body);
        await tx`INSERT INTO schema_migrations (filename, sha256) VALUES (${file}, ${hash})`;
        if (dryRun) throw new Error("__DRY_RUN__");
      });
      console.log(`applied ${file}`);
    } catch (e) {
      if (String((e as Error).message) === "__DRY_RUN__") console.log(`dry run ok ${file} (rolled back)`);
      else throw e;
    }
  }
  if (pending === 0) console.log("no pending migrations");
} catch (e) {
  console.error("migration failed:", redact(String((e as Error).message)));
  process.exitCode = 1;
} finally {
  await sql.close();
}
