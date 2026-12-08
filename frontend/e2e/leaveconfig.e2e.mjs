import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const DEMO_PW = 'demo-password-123';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 404|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = async (path) => { await page.goto(BASE + '/#/pp/overview'); await page.goto(BASE + '/#' + path); };   // bounce so the page remounts and re-reads data written through the API
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
// WP-11: holiday and leave-type configuration. The demo seed is flagged DEMO; a Holiday record changes the working-day count; the statutory view leaves demo rows out.
//   BASE=http://127.0.0.1:18080 node leaveconfig.e2e.mjs
let EMP;
await step('sign in as admin', async () => { await login('admin', ADMIN_PW); });
await step('Holiday and Leave types are configuration kinds in the Admin Console, the demo leave types are flagged DEMO', async () => {
  await page.goto(BASE + '/#/admin/modules');
  await page.getByRole('table', { name: /Leave types.*records/ }).waitFor();
  const t = await text(page.getByRole('table', { name: /Leave types.*records/ }));
  expect(/Annual leave/.test(t) && /DEMO/.test(t), t.slice(0, 300));
  await page.getByText(/^Holidays/).first().waitFor();
});
await step('a Holiday record takes a day out of a leave request', async () => {
  const emp = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Leave e2e (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Staff', employmentType: 'PERMANENT', joiningDate: '2025-04-01' }, lines: [] }), 'employee');
  const mk = async () => must(await api('/api/hcm/docs/LEAVEREQUEST', 'POST', { header: { employee: emp.number, leaveType: 'UNPAID', fromDate: '2027-03-01', toDate: '2027-03-05' }, lines: [] }), 'leave');
  expect((await mk()).data.days === 5, 'five working days without a holiday');
  must(await api('/api/config/reference/hcm/HOLIDAY', 'POST', { code: 'E2E-H', active: true, fields: { name: 'E2E holiday', date: '2027-03-03' } }), 'holiday');
  expect((await mk()).data.days === 4, 'four with the holiday');
  EMP = emp.number;
});
await step('the statutory balance leaves the demo leave types out', async () => {
  const all = must(await api(`/api/hcm/leave-balance?employee=${EMP}&year=2027`), 'balance');
  const stat = must(await api(`/api/hcm/leave-balance?employee=${EMP}&year=2027&statutory=true`), 'statutory');
  expect(all.rows.length >= 3 && all.rows.every((r) => r.demo === true), JSON.stringify(all.rows.map((r) => r.leaveType)));
  expect(stat.rows.length === 0, 'statutory rows: ' + JSON.stringify(stat.rows.map((r) => r.leaveType)));
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
