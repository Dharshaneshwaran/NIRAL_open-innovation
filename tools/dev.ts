// `bun run dev` (repo root): starts the worker, the API and the web app together, with their output
// in this one terminal (each line prefixed), and stops all three on Ctrl+C. Reads the repo-root .env.
// Needs: Python 3.11 with uv (worker), Rust/cargo (API), bun (web). See tools/README.md.
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";

const root = join(import.meta.dir, "..");
const envFile = join(root, ".env");
if (!existsSync(envFile)) {
  console.error("Missing .env in the repo root. Copy .env.example to .env and fill it in.");
  process.exit(1);
}
// Same parsing as the other dev scripts: KEY=value lines, no quotes handling, comments ignored.
const env: Record<string, string> = { ...(process.env as Record<string, string>) };
for (const line of readFileSync(envFile, "utf8").split(/\r?\n/)) {
  const m = line.match(/^([A-Z0-9_]+)=(.*)$/);
  if (m) env[m[1]] = m[2];
}
const apiAddr = env.HYPERMIND_API_ADDR || "127.0.0.1:8080";
const workerUrl = env.WORKER_URL || "http://127.0.0.1:8081";

const isWin = process.platform === "win32";
const services = [
  { name: "worker", color: 35, cwd: "services/worker", cmd: [isWin ? "python" : "python3.11", "-m", "uv", "run", "hypermind-worker"] },
  { name: "api", color: 36, cwd: "services/api", cmd: ["cargo", "run"], extra: { CARGO_TARGET_DIR: "target/cli" } },
  { name: "web", color: 32, cwd: "apps/web", cmd: ["bun", "run", "dev"] },
];

// Ports already taken means another copy is running: say so instead of starting a broken second one.
async function inUse(url: string) {
  try {
    await fetch(url, { signal: AbortSignal.timeout(1500) });
    return true;
  } catch {
    return false;
  }
}
const busy = [];
if (await inUse(`${workerUrl}/healthz`)) busy.push(`worker (${workerUrl})`);
if (await inUse(`http://${apiAddr}/healthz`)) busy.push(`API (http://${apiAddr})`);
if (await inUse("http://127.0.0.1:3000")) busy.push("web (http://127.0.0.1:3000)");
if (busy.length) {
  console.error(`Already running: ${busy.join(", ")}. Stop those first (close their windows), then run again.`);
  process.exit(1);
}

const children: ReturnType<typeof Bun.spawn>[] = [];
async function pipe(stream: ReadableStream<Uint8Array> | null, prefix: string) {
  if (!stream) return;
  const dec = new TextDecoder();
  let rest = "";
  for await (const chunk of stream) {
    const lines = (rest + dec.decode(chunk, { stream: true })).split(/\r?\n/);
    rest = lines.pop() ?? "";
    for (const l of lines) if (l.trim()) console.log(prefix + l);
  }
  if (rest.trim()) console.log(prefix + rest);
}
for (const s of services) {
  const prefix = `\x1b[${s.color}m${s.name.padEnd(6)}|\x1b[0m `;
  const child = Bun.spawn(s.cmd, {
    cwd: join(root, s.cwd),
    env: { ...env, ...(s.extra ?? {}), PYTHONUNBUFFERED: "1", FORCE_COLOR: "1" },
    stdout: "pipe",
    stderr: "pipe",
  });
  children.push(child);
  pipe(child.stdout, prefix);
  pipe(child.stderr, prefix);
  child.exited.then(code => {
    if (!stopping) console.log(`${prefix}exited with code ${code}`);
  });
}

let stopping = false;
function stop() {
  if (stopping) return;
  stopping = true;
  console.log("\nStopping worker, API and web...");
  for (const c of children) {
    // On Windows the services run child processes of their own (uv -> python, cargo -> the API):
    // end the whole process tree, or ports stay taken.
    if (isWin) Bun.spawnSync(["taskkill", "/PID", String(c.pid), "/T", "/F"], { stdout: "ignore", stderr: "ignore" });
    else c.kill("SIGTERM");
  }
  setTimeout(() => process.exit(0), 1500);
}
process.on("SIGINT", stop);
process.on("SIGTERM", stop);

// Tell the user when everything answers (the API compiles on first run, which can take minutes).
const t0 = Date.now();
const wait = async (url: string) => {
  while (!stopping) {
    if ((await fetch(url, { signal: AbortSignal.timeout(3000) }).then(r => r.ok, () => false))) return true;
    await Bun.sleep(2000);
  }
  return false;
};
const [w, a, s] = await Promise.all([wait(`${workerUrl}/healthz`), wait(`http://${apiAddr}/readyz`), wait("http://127.0.0.1:3000")]);
if (w && a && s) {
  console.log(`\n\x1b[1mHyperMind is running\x1b[0m (${Math.round((Date.now() - t0) / 1000)} s)`);
  console.log(`  Web:  http://127.0.0.1:3000`);
  console.log(`  API:  http://${apiAddr}   MCP: http://${apiAddr}/mcp`);
  console.log(`  Press Ctrl+C to stop everything.\n`);
}
