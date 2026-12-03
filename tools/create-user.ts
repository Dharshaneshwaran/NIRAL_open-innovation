// Creates (or resets the password of) an email/password account (ADR 0009).
// The password is read from the HM_PASSWORD environment variable so it never appears in the
// command line or shell history. Stored as an argon2id hash (Bun.password), never in plain text.
//
// Usage (repo root):
//   $env:HM_PASSWORD = '<password>'; bun --env-file=.env tools/create-user.ts <email> "<Display name>" [--team "<Team name>"]
//   (macOS/Linux: HM_PASSWORD='<password>' bun --env-file=.env tools/create-user.ts ...)
import { SQL } from "bun";

const [email, displayName, flag, teamName] = process.argv.slice(2);
const password = process.env.HM_PASSWORD ?? "";
if (!email || !displayName || !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) {
  console.error('usage: HM_PASSWORD=... bun --env-file=.env tools/create-user.ts <email> "<Display name>" [--team "<Team name>"]');
  process.exit(1);
}
if (password.length < 8) {
  console.error("HM_PASSWORD must be at least 8 characters");
  process.exit(1);
}
const hash = await Bun.password.hash(password, { algorithm: "argon2id" });
const sql = new SQL(process.env.DATABASE_URL);
try {
  const [user] = await sql`
    INSERT INTO users (email, password_hash, display_name) VALUES (${email.trim()}, ${hash}, ${displayName.trim()})
    ON CONFLICT (lower(email)) DO UPDATE SET password_hash = EXCLUDED.password_hash, display_name = EXCLUDED.display_name
    RETURNING id, (xmax = 0) AS created`;
  // Existing sessions end when the password is reset.
  if (!user.created) await sql`UPDATE sessions SET revoked_at = now() WHERE user_id = ${user.id} AND revoked_at IS NULL`;
  console.log(`${user.created ? "created" : "updated"} user ${email} (${user.id})`);
  if (flag === "--team" && teamName) {
    const existing = await sql`SELECT t.id FROM teams t JOIN members m ON m.team_id = t.id WHERE m.user_id = ${String(user.id)} AND t.name = ${teamName}`;
    if (existing.length) console.log(`already a member of team "${teamName}" (${existing[0].id})`);
    else {
      const [team] = await sql`INSERT INTO teams (name) VALUES (${teamName}) RETURNING id`;
      await sql`INSERT INTO members (team_id, user_id, display_name, role) VALUES (${team.id}, ${String(user.id)}, ${displayName.trim()}, 'owner')`;
      console.log(`created team "${teamName}" (${team.id}) with this user as owner`);
    }
  }
} finally {
  await sql.close();
}
