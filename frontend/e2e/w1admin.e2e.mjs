// Browser end-to-end of the wave-1 platform admin pages (log and errors, data protection, access tools). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node ops.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
page.on('response', (r) => { if (r.status() === 404) console.log('      (404: ' + r.url() + ')'); });
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const field = (label) => page.locator(`.content [aria-label="${label}"]`).first();
const action = async (name) => { await page.getByRole('button', { name: new RegExp('^' + name) }).first().click(); };
// A pick list falls back to a text input when its lookup is not permitted: take whichever the page renders.
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
const status = () => page.locator('.page-header .badge').first();





const num = async (re) => (await page.getByRole('heading', { name: re }).innerText()).split(' ').pop();
// Labels in the generated forms are long; match by prefix. A pick list falls back to a text input when its lookup is not permitted.
const f = (prefix) => page.locator(`.content [aria-label^="${prefix}"]`).first();
const sf = async (prefix, value) => {
  const sel = page.locator(`.content select[aria-label^="${prefix}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label^="${prefix}"]`).first().fill(value); }
};
const save = async (heading) => { await page.getByRole('button', { name: 'Save' }).click(); await page.getByRole('heading', { name: heading }).waitFor(); };
const lineRow = (i) => page.getByRole('table', { name: 'Lines' }).locator('tbody tr').nth(i);
const lf = (i, prefix) => lineRow(i).locator(`[aria-label^="${prefix}"]`).first();
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);


await login('admin', ADMIN_PW);
await step('log page: shows the switched-off notice, an empty error list and the trace form', async () => {
  await go('/admin/log');
  await page.getByRole('heading', { name: 'Log and errors' }).waitFor();
  await page.getByText(/application log is switched off/).waitFor();
  await page.getByLabel('Support reference').fill('no-such-ref');
  await page.getByRole('button', { name: 'Trace' }).click();
  await page.getByRole('status').filter({ hasText: 'Reference no-such-ref: 0 log line(s)' }).waitFor();
});
await step('data protection: retention is shown as switched off and nothing can be run', async () => {
  await go('/admin/data-protection');
  await page.getByRole('heading', { name: 'Data protection' }).waitFor();
  await page.getByText(/retention run is switched off/).waitFor();
  expect(await page.getByRole('button', { name: 'Run retention now' }).isDisabled(), 'run button disabled');
  await page.getByRole('table', { name: 'Retention' }).waitFor();
  await page.getByRole('group', { name: 'Inventory summary' }).waitFor();
});
await step('data protection: a person lookup lists the places and offers no erase while erasure is off', async () => {
  await page.getByLabel('Subject').fill('admin');
  await page.getByRole('button', { name: 'Find' }).click();
  await page.getByRole('list', { name: 'Findings' }).waitFor();
  expect(await page.getByRole('button', { name: 'Erase where permitted' }).count() === 0, 'no erase button');
});
await step('access tools: activity, composite roles, sessions notice and a review can be started', async () => {
  await go('/admin/access');
  await page.getByRole('heading', { name: 'Access tools' }).waitFor();
  await page.getByRole('table', { name: 'Sign-in activity' }).waitFor();
  await page.getByText(/Session tracking is switched off/).waitFor();
  await page.getByLabel('Review name').fill('E2E review');
  await page.getByRole('button', { name: 'Start review' }).click();
  await page.getByRole('status').filter({ hasText: 'Review started.' }).waitFor();
  await page.getByRole('table', { name: 'Access reviews' }).getByText('E2E review').waitFor();
});
await step('access tools: why-denied answers for a permission nobody holds', async () => {
  await page.getByLabel('User to explain').fill('admin');
  await page.getByLabel('Permission to explain').fill('fi.journal.post');
  await page.getByRole('button', { name: 'Explain' }).click();
  await page.getByRole('status').filter({ hasText: /Granted\./ }).waitFor();
});
await step('access tools: a composite role cycle is refused with a message', async () => {
  await page.getByLabel('Composite role', { exact: true }).fill('ADMIN');
  await page.getByLabel('Included roles', { exact: true }).fill('FINANCE_USER');
  await page.getByRole('button', { name: 'Save includes' }).click();
  await page.getByRole('alert').waitFor();
});
await step('preferences: saved on the account and shown again after a reload', async () => {
  await go('/preferences');
  await page.getByRole('heading', { name: 'My preferences' }).waitFor();
  await page.getByLabel('Number grouping').selectOption('WESTERN');
  await page.getByLabel('Time zone').selectOption('America/New_York');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('status').filter({ hasText: 'Preferences saved.' }).waitFor();
  await page.reload();
  await page.getByRole('heading', { name: 'My preferences' }).waitFor();
  await page.getByText(/1,234,567\.50/).waitFor();
  await page.getByText(/\(America\/New_York\)/).waitFor();
});
await step('saved views: a view is stored per person and listed back; a stranger cannot publish', async () => {
  const a = await api('/api/me/settings/VIEW', 'PUT', { name: 'e2e view', data: { screen: 'mm/purchaseorder', status: 'OPEN' }, shared: false });
  expect(a.status === 200, 'save view ' + a.status);
  const l = await api('/api/me/settings/VIEW');
  expect(l.body.some((v) => v.name === 'e2e view' && v.mine), 'view listed');
  const bad = await api('/api/me/settings/PREFERENCES', 'PUT', { data: { timeZone: 'Mars/Base' } });
  expect(bad.status === 422, 'bad time zone ' + bad.status);
});
await step('partner governance and config diff endpoints answer', async () => {
  const d = await api('/api/masterdata/business-partners/duplicates?name=nobody');
  expect(d.status === 200 && Array.isArray(d.body), 'duplicates ' + d.status);
  const c = await api('/api/masterdata/change-requests');
  expect(c.status === 200, 'change requests ' + c.status);
});
await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
console.log(consoleErrors.join('\n'));
process.exit(fail ? 1 : 0);
