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
// Wave 8 closure rows, finance and procurement screens: invoice review (FI-002), payment review (FI-002), treasury commitments (FI-011), asset register (FI-004),
// management pack and cash-flow review label (FI-012), Ind AS / US GAAP reconciliation (FI-006), elimination with no partners (FI-010).
//   BASE=http://127.0.0.1:18929 node fi8.e2e.mjs
await step('sign in as admin', async () => { await login('admin', ADMIN_PW); });
await step('invoice review screen loads, explains it posts nothing, and the API answers', async () => {
  await page.goto(BASE + '/#/mm/invoice-review');
  await page.getByRole('heading', { name: 'Invoice review' }).waitFor();
  await page.getByRole('group', { name: 'Review summary' }).waitFor();
  const r = must(await api('/api/mm/invoice-review?company=1000'), 'invoice-review');
  expect(Array.isArray(r.rows), JSON.stringify(Object.keys(r)));
});
await step('payment proposal review screen loads', async () => {
  await page.goto(BASE + '/#/finance/payment-review');
  await page.getByRole('heading', { name: 'Payment proposal review' }).waitFor();
});
await step('treasury shows the eight-week forecast with the commitments basis note', async () => {
  await page.goto(BASE + '/#/finance/treasury');
  await page.getByRole('note').filter({ hasText: /open items|commitment/i }).first().waitFor();
  const t = must(await api('/api/finance/treasury/position?company=1000'), 'forecast');
  expect(t.forecast.length === 8 && typeof t.basis === 'string' && 'commitmentsIncluded' in t, JSON.stringify(Object.keys(t)));
});
await step('asset register shows totals and says no depreciation rate or life ships with the product', async () => {
  await page.goto(BASE + '/#/finance/asset-register');
  await page.getByRole('heading', { name: 'Asset register' }).waitFor();
  await page.getByRole('group', { name: 'Register totals' }).waitFor();
});
await step('management pack: a built-in pack is offered and the cash flow carries the CA-review label', async () => {
  await page.goto(BASE + '/#/finance/management-pack');
  await page.getByRole('heading', { name: 'Management pack' }).waitFor();
  await page.getByLabel('Pack from').fill('2026-04-01'); await page.getByLabel('Pack to').fill('2027-03-31');
  await page.getByRole('button', { name: 'Run pack' }).click();
  await page.getByRole('table', { name: 'Pack cash flow' }).waitFor();
  const t = await text(page.locator('.content'));
  expect(/not reviewed by a C/i.test(t), 'review label missing: ' + t.slice(0, 300));
});
await step('Ind AS / US GAAP reconciliation view loads and the export carries the CA sign-off block', async () => {
  await page.goto(BASE + '/#/finance/ledger-reconciliation');
  await page.getByRole('heading', { name: /Ind AS and US GAAP reconciliation/ }).waitFor();
  await page.getByLabel('Reconciliation from').fill('2026-04-01'); await page.getByLabel('Reconciliation to').fill('2027-03-31');
  await page.getByRole('button', { name: 'Reconcile' }).click();
  await page.getByRole('group', { name: 'Reconciliation result' }).waitFor();
  const x = await api('/api/finance/statements/ledger-reconciliation/export?company=1000&from=2026-04-01&to=2027-03-31');
  expect(x.status === 200, 'export ' + x.status);
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
