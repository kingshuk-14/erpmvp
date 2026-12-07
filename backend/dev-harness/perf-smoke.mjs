// Performance SMOKE test: signs in to a running harness (or any AlphaVyne back end) and fires concurrent GETs at read endpoints,
// reporting throughput and latency percentiles, and fails if the error rate or p95 breaks the thresholds.
//   BASE=http://127.0.0.1:18080 CONCURRENCY=8 DURATION_S=10 P95_MS=500 node perf-smoke.mjs
// WHAT THIS PROVES against the in-memory harness: the controllers, JSON writing and permission checks do not collapse or leak under
// light concurrency, and a regression of an order of magnitude in handler cost shows up. WHAT IT DOES NOT PROVE: anything about
// PostgreSQL, the connection pool, Spring, JIT warm-up of the real service, TLS, the network or capacity planning. Do not quote its numbers as sizing.
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const N = Number(process.env.CONCURRENCY ?? 8), SECS = Number(process.env.DURATION_S ?? 10), P95 = Number(process.env.P95_MS ?? 500);
const PATHS = (process.env.PATHS ?? '/api/auth/me,/api/finance/accounts,/api/launcher/modules,/api/iam/users,/api/events/outbox,/api/fi/documents/JOURNAL').split(',');

const login = await fetch(`${BASE}/api/auth/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: 'admin', password: PW }) });
const tok = (await login.json()).token;
if (!tok) { console.error('login failed (is MFA on? the harness signs in password-only unless -Dharness.mfa=on)'); process.exit(2); }
const lat = new Map(PATHS.map((p) => [p, []])), status = new Map();
let stop = false;
async function worker(i) {
  let k = i;
  while (!stop) {
    const p = PATHS[k++ % PATHS.length], t0 = performance.now();
    let s = 0;
    try { const r = await fetch(BASE + p, { headers: { Authorization: `Bearer ${tok}` } }); s = r.status; await r.arrayBuffer(); } catch { s = 0; }
    lat.get(p).push(performance.now() - t0);
    const key = `${p} ${s}`; status.set(key, (status.get(key) ?? 0) + 1);
  }
}
const t0 = Date.now();
setTimeout(() => { stop = true; }, SECS * 1000);
await Promise.all(Array.from({ length: N }, (_, i) => worker(i)));
const secs = (Date.now() - t0) / 1000;
const pct = (a, q) => a.length ? [...a].sort((x, y) => x - y)[Math.min(a.length - 1, Math.floor(q * a.length))] : NaN;
let total = 0, bad = 0, worst = 0;
console.log(`concurrency=${N} duration=${secs.toFixed(1)}s base=${BASE}`);
for (const [p, a] of lat) { total += a.length; worst = Math.max(worst, pct(a, 0.95)); console.log(`${p.padEnd(34)} n=${String(a.length).padStart(6)} p50=${pct(a, 0.5).toFixed(1)}ms p95=${pct(a, 0.95).toFixed(1)}ms max=${Math.max(...a, 0).toFixed(1)}ms`); }
for (const [k, c] of status) { const code = Number(k.split(' ').pop()); if (code === 0 || code >= 500 || code === 401) bad += c; if (code !== 200) console.log(`  non-200: ${k} x${c}`); }
console.log(`requests=${total} rps=${(total / secs).toFixed(0)} errors(5xx/401/network)=${bad} worst-p95=${worst.toFixed(1)}ms`);
const failed = bad > 0 || worst > P95;
console.log(failed ? `SMOKE FAILED (errors>0 or p95>${P95}ms)` : 'SMOKE OK');
process.exit(failed ? 1 : 0);
