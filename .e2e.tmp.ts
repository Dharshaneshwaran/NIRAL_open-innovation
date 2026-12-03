// End-to-end check (not committed): call the running worker like the Rust API will.
import { SQL } from "bun";
const url = process.env.WORKER_URL!, key = process.env.INTERNAL_KEY!;
const post = (body: unknown, k = key) =>
  fetch(url + "/internal/embed", { method: "POST", headers: { "content-type": "application/json", "x-internal-key": k }, body: JSON.stringify(body) });

const health = await (await fetch(url + "/healthz")).json();
console.log("healthz:", JSON.stringify(health));

const r = await post({ texts: ["dark pricing cards"], kinds: ["text", "image_text"] });
const j: any = await r.json();
const norm = (v: number[]) => Math.sqrt(v.reduce((s, x) => s + x * x, 0)).toFixed(5);
console.log("embed:", r.status, "text dim", j.text[0].length, "norm", norm(j.text[0]), "| image_text dim", j.image_text[0].length, "norm", norm(j.image_text[0]));

console.log("wrong key:", (await post({ texts: ["x"] }, "wrong")).status, "| empty texts:", (await post({ texts: [] })).status);

const ts: number[] = [];
for (let i = 0; i < 20; i++) { const t0 = performance.now(); await (await post({ texts: ["how do I set up tailwind in next.js"], kinds: ["text", "image_text"] })).json(); ts.push(performance.now() - t0); }
ts.sort((a, b) => a - b);
console.log(`HTTP round trip, both kinds: median ${ts[10].toFixed(1)} ms, p95 ${ts[18].toFixed(1)} ms`);

const sql = new SQL(process.env.DATABASE_URL);
const rows = await sql`select collection, vector_name, model, dim from vector_indexes order by collection`;
await sql.close();
const want: Record<string, [string, number]> = { text: [j.models.text, 384], image: [j.models.image_text, 768] };
for (const row of rows) {
  const [m, d] = want[row.vector_name];
  console.log(`vector_indexes ${row.collection}: ${row.model === m && row.dim === d ? "MATCHES" : "MISMATCH"} worker models`);
}
