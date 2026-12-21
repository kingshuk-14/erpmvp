// Browser end-to-end of the period-end close checklist (FI-007): automatic checks, accrual journals with auto-reversal, manual sign-off, closing the period, analytics. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node close.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const DEMO_PW = 'demo-password-123';
const SHOTS = process.env.SHOTS ?? '/tmp/avb_w4/shots';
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
page.setDefaultTimeout(20000);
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



const must = (r, what) => { expect(r.status >= 200 && r.status < 300, `${what}: HTTP ${r.status} ${JSON.stringify(r.body)?.slice(0, 200)}`); return r.body; };
const confirm = async (name) => page.getByRole('button', { name: new RegExp('^(' + name + '|Run|Confirm|Submit)') }).last().click();
let CL;
await login('admin', ADMIN_PW);
await step('setup: an accrual template (rent, reversed next period) is configured as reference data', async () => {
  await go('/finance/docs/closerun');
  must(await api('/api/config/reference/fi/ACCRUAL_TEMPLATE', 'POST', { code: 'E2E-RENT', active: true, fields: { name: 'Rent accrual (e2e demo)', kind: 'ACCRUAL', debitAccount: '550100', creditAccount: '240100', amount: 500000, autoReverse: 'YES' } }), 'template');
});
await step('controller: creates the checklist for October through the form and starts it; default tasks appear', async () => {
  await go('/finance/docs/closerun/new');
  await setField('Company code', '1000');
  await field('Period (YYYY-MM)').fill('2026-10');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Period-end close checklist CL-/ }).waitFor();
  CL = (await page.getByRole('heading', { name: /CL-/ }).innerText()).split(' ').pop();
  await action('Start');
  await page.getByRole('table', { name: 'Close tasks' }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Close tasks' }))).includes('Trial balance balances'), 'default tasks');
});
await step('automatic checks pass; closing is refused while the manual task is open', async () => {
  await action('Run the automatic checks');
  await page.getByText(/Run the automatic checks: done\./).waitFor();
  // the success message appears when the POST returns; the task table refetches a moment later, so wait for it instead of reading it at once
  await page.waitForFunction(() => (document.querySelector('table[aria-label="Close tasks"]')?.innerText.match(/DONE/g) ?? []).length === 3);
  const t = await text(page.getByRole('table', { name: 'Close tasks' }));
  expect((t.match(/DONE/g) ?? []).length === 3 && t.includes('OPEN'), t);
  await action('Close the period');
  await page.getByText(/cannot be closed/).waitFor();
});
await step('accrual journals are posted at period end and the rent accrual is reversed on 1 November', async () => {
  await action('Post accrual and deferral journals');
  await page.getByRole('table', { name: 'Accrual journals' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Accrual journals' }));
  expect(t.includes('E2E-RENT') && /RV\//.test(t), t);
});
await step('the manual task is signed off, the period is closed and the analytics count one closed checklist', async () => {
  await action('Sign off a manual task');
  await page.locator('[aria-label^="Task number"]').last().fill('4');
  await confirm('Sign off a manual task');
  await page.getByText(/Sign off a manual task: done\./).waitFor();
  await action('Close the period');
  await page.getByText(/Close the period: done\./).waitFor();
  await page.locator('.page-header .badge', { hasText: 'CLOSED' }).waitFor();
  await page.getByLabel('Close analytics').getByText('1').first().waitFor();
  const per = must(await api('/api/finance/periods?company=1000'), 'periods').find((p) => p.id === '2026-10');
  expect(per && per.status === 'CLOSED', 'period 2026-10 is closed in the ledger: ' + JSON.stringify(per));
});
await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
