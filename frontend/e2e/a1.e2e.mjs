// Browser end-to-end of wave A1 (people and platform): request id in the response and in error messages, System page, HCM report pages, skills search, substitutes card on Approvals,
// notifications page, CSV export off by default. Demo data. BASE=http://127.0.0.1:18080 node a1.e2e.mjs (restart the harness first)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });
let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1360, height: 1000 } });
const page = await ctx.newPage();
const errors = [];
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[01349]|status of 42[0-9]|status of 409/.test(m.text())) errors.push(m.text()); });
page.setDefaultTimeout(10000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-a1-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };
const go = (path) => page.goto(BASE + '/#' + path);
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t, 'X-Request-Id': 'e2e-request-0001' }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, rid: r.headers.get('x-request-id'), body: await r.json().catch(() => null) };
}, [path, method, body]);

await page.goto(BASE + '/#/login'); await page.reload();
await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();

await step('request id is echoed and appears in error bodies', async () => {
  const r = await api('/api/auth/me');
  expect(r.rid === 'e2e-request-0001', `header ${r.rid}`);
  const e = await api('/api/hcm/docs/NOPE_KIND/XX-1');
  expect(e.status >= 400 && e.body?.requestId === 'e2e-request-0001', `error body ${JSON.stringify(e.body)}`);
});
await step('System page shows indicators and jobs', async () => {
  await go('/admin/system');
  await page.getByRole('heading', { name: 'System' }).first().waitFor();
  await page.getByText('Outbox events waiting').first().waitFor();
});
for (const [path, heading] of [['/hcm/utilisation', 'Utilisation and bench'], ['/hcm/skillsearch', 'Skills search'], ['/hcm/probation', 'Probation due'], ['/hcm/employeereport', 'Employee report'], ['/hcm/missingtimesheets', 'Missing timesheets'], ['/hcm/timeevaluation', 'Time evaluation']]) {
  await step(`HCM page ${heading}`, async () => { await go(path); await page.getByRole('heading', { name: heading }).first().waitFor(); });
}
await step('new HCM document types open from the menu', async () => {
  for (const k of ['leave_adjustment', 'resignation', 'empskill']) { await go('/hcm/' + k); await page.getByRole('table').or(page.getByText(/yet\./)).first().waitFor(); }
});
await step('Approvals page offers substitutes', async () => {
  await go('/approvals'); await page.getByText('My substitutes').first().waitFor();
  await page.getByLabel('Substitute', { exact: true }).fill('nobody-here'); await page.getByRole('button', { name: 'Add substitute' }).click();
  await page.getByText(/not an active login|Substitute saved/).first().waitFor();
});
await step('Notifications page loads', async () => { await go('/notifications'); await page.getByRole('heading', { name: 'Notifications' }).first().waitFor(); });
await step('list export is off by default', async () => {
  await go('/mm/po'); await page.getByRole('heading', { name: /Purchase order/i }).first().waitFor();
  expect(await page.getByRole('button', { name: 'Export CSV' }).count() === 0, 'button visible with the flag off');
  const r = await api('/api/records/export/mm/PO');
  expect(r.status === 403, `export status ${r.status}`);
});
await step('no console errors', async () => { expect(errors.length === 0, errors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
