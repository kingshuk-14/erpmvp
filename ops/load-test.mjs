// Load test for a REAL deployment (PLATFORM-131). Ramps virtual users to the target, holds, ramps down; mixes read endpoints with an optional write
// scenario; writes a JSON report; exits 1 when an error-rate or p95 target is missed. Node 20+, no dependencies.
//
//   BASE=https://erp.test.example USER_NAME=loadtest ADMIN_PW=... USERS=200 RAMP_S=60 HOLD_S=300 P95_MS=800 ERROR_PCT=1 node ops/load-test.mjs
//   WRITE_PATH=/api/notify/mine/read-all   (optional POST mixed in at WRITE_PCT percent of iterations; default none: a load test must not create business data by accident)
//   REPORT=load-report.json
//
// Targets (P95_MS, ERROR_PCT, USERS) are YOURS: nothing here is a promise of the software. Run it against a test environment loaded with production-like data volume
// (use the data-migration importers or a restored copy), never against production. Numbers from the in-memory harness (backend/standin/perf-smoke.mjs) say nothing about capacity.
import { writeFileSync } from 'node:fs';

const BASE = process.env.BASE ?? '';
const USER_NAME = process.env.USER_NAME ?? 'admin', PW = process.env.ADMIN_PW ?? '';
const USERS = Number(process.env.USERS ?? 50), RAMP = Number(process.env.RAMP_S ?? 30), HOLD = Number(process.env.HOLD_S ?? 60);
const P95 = Number(process.env.P95_MS ?? 800), ERR = Number(process.env.ERROR_PCT ?? 1), THINK = Number(process.env.THINK_MS ?? 500);
const PATHS = (process.env.PATHS ?? '/api/auth/me,/api/launcher/modules,/api/workflow/inbox,/api/notify/mine/count,/api/records/meta/hcm,/api/hcm/docs/EMPLOYEE,/api/mm/docs/PO,/api/ops/system').split(',');
const WRITE = process.env.WRITE_PATH ?? '', WRITE_PCT = Number(process.env.WRITE_PCT ?? 0);
if (!BASE || !PW) { console.error('Set BASE and ADMIN_PW (and USER_NAME). See the header of this file.'); process.exit(2); }

const login = await fetch(`${BASE}/api/auth/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: USER_NAME, password: PW }) });
const tok = (await login.json().catch(() => ({}))).token;
if (!tok) { console.error('login failed (MFA on? use a service login without MFA in the test environment)'); process.exit(2); }

const lat = new Map(PATHS.concat(WRITE ? [`POST ${WRITE}`] : []).map((p) => [p, []])), codes = new Map();
let stop = false, active = 0;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function vu(startAt) {
  await sleep(startAt);
  active++;
  let i = Math.floor(Math.random() * PATHS.length);
  while (!stop) {
    const post = WRITE && Math.random() * 100 < WRITE_PCT, p = post ? `POST ${WRITE}` : PATHS[i++ % PATHS.length], t0 = performance.now();
    let s = 0;
    try { const r = await fetch(BASE + (post ? WRITE : p), { method: post ? 'POST' : 'GET', headers: { Authorization: `Bearer ${tok}`, 'Content-Type': 'application/json' }, body: post ? '{}' : undefined }); s = r.status; await r.arrayBuffer(); } catch { s = 0; }
    lat.get(p).push(performance.now() - t0);
    codes.set(`${p} ${s}`, (codes.get(`${p} ${s}`) ?? 0) + 1);
    await sleep(THINK * (0.5 + Math.random()));
  }
  active--;
}
const t0 = Date.now();
const all = Array.from({ length: USERS }, (_, k) => vu((k / USERS) * RAMP * 1000));
setTimeout(() => { stop = true; }, (RAMP + HOLD) * 1000);
await Promise.all(all);
const secs = (Date.now() - t0) / 1000;
const pct = (a, q) => (a.length ? [...a].sort((x, y) => x - y)[Math.min(a.length - 1, Math.floor(q * a.length))] : null);
const rows = [...lat].map(([p, a]) => ({ path: p, n: a.length, p50: pct(a, 0.5), p95: pct(a, 0.95), p99: pct(a, 0.99), max: a.length ? Math.max(...a) : null }));
let total = 0, bad = 0;
for (const [k, c] of codes) { const code = Number(k.split(' ').pop()); total += c; if (code === 0 || code >= 500 || code === 401 || code === 403) bad += c; }
const worstP95 = Math.max(...rows.map((r) => r.p95 ?? 0)), errPct = total ? (bad * 100) / total : 100;
const report = { base: BASE, users: USERS, rampS: RAMP, holdS: HOLD, seconds: secs, requests: total, rps: total / secs, errorPct: errPct, worstP95, targets: { P95, ERR }, rows, statusCounts: Object.fromEntries(codes), ok: worstP95 <= P95 && errPct <= ERR };
writeFileSync(process.env.REPORT ?? 'load-report.json', JSON.stringify(report, null, 2));
for (const r of rows) console.log(`${r.path.padEnd(40)} n=${String(r.n).padStart(7)} p50=${r.p50?.toFixed(0)}ms p95=${r.p95?.toFixed(0)}ms p99=${r.p99?.toFixed(0)}ms`);
console.log(`users=${USERS} requests=${total} rps=${(total / secs).toFixed(0)} errors=${errPct.toFixed(2)}% worst-p95=${worstP95.toFixed(0)}ms -> ${report.ok ? 'TARGETS MET' : 'TARGETS MISSED'}`);
process.exit(report.ok ? 0 : 1);
