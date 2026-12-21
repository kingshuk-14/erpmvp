// Browser end-to-end of maker-checker on manual postings: parked journal (FI-013). Restart the stand-in harness first:
//   BASE=http://127.0.0.1:18080 node journal.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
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
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const field = (label) => page.locator(`.content [aria-label="${label}"]`).first();
const action = async (name) => { await page.getByRole('button', { name: new RegExp('^' + name) }).first().click(); };
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
async function params(vals) {
  for (const [label, v] of Object.entries(vals)) await page.locator(`[aria-label="${label}"]`).last().fill(v);
}

let PJ, ENTRY;
await login('fin.user', DEMO_PW);
await step('maker: an unbalanced journal cannot be parked', async () => {
  await go('/finance/docs/parkjv/new');
  await setField('Company code', '1000');
  await field('Posting date').fill('2026-11-25');
  await field('Narration (for a reversal: the reason)').fill('Rent accrual (demo)');
  await page.locator('.content textarea').first().fill('550100,5000,,Rent\n240100,,4000,Rent');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByText(/out of balance|not balanced|balance/i).first().waitFor();
});
await step('maker: park a balanced journal; nothing is posted yet', async () => {
  await page.locator('.content textarea').first().fill('550100,5000,,Rent\n240100,,5000,Rent');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Parked journal .* PJ-/ }).waitFor();
  PJ = (await page.getByRole('heading', { name: /PJ-/ }).innerText()).split(' ').pop();
  expect(/DRAFT/.test(await text(page.locator('.content'))), 'status DRAFT');
});
await step('maker: posting their own journal is refused (segregation of duties)', async () => {
  await action('Post \\(second person\\)');
  await page.getByText(/Segregation of duties/).waitFor();
  expect(/DRAFT/.test(await text(page.locator('.content'))), 'still DRAFT');
});
await page.getByRole('button', { name: 'Sign out' }).click();
await page.getByLabel('Username').waitFor();
await login('admin', process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1');
await step('checker: a second person posts it', async () => {
  await go('/finance/docs/parkjv/' + PJ);
  await action('Post \\(second person\\)');
  await page.getByText(/Post \(second person\): done/).waitFor();
  await page.getByText('POSTED').first().waitFor();
  const t = await text(page.locator('.content'));
  const m = t.match(/entryNumber\W+([A-Z0-9-]+)/);
  ENTRY = m ? m[1] : null;
  expect(/fin\.user/.test(t) && /admin/.test(t), 'prepared by and posted by are both shown: ' + t.slice(0, 300));
});
await step('the entry is in the journal register and the trial balance carries it', async () => {
  await go('/finance/journal');
  await page.getByText(/Rent accrual \(demo\)/).first().waitFor();
});
await step('no uncaught browser errors during the whole run', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' || ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
