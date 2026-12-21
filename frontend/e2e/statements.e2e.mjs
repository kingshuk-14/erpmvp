// Browser end-to-end of statements depth: cash flow, comparative statements, drill-down. Restart the stand-in harness first.
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });
let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');

await page.goto(BASE + '/#/login');
await page.getByLabel('Username').fill('admin');
await page.getByLabel('Password').fill(process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1');
await page.getByRole('button', { name: 'Sign in' }).click();
await page.getByTestId('whoami').waitFor();
await page.goto(BASE + '/#/finance/statements');

await step('cash flow tab: indirect statement reconciles to the cash line', async () => {
  await page.getByRole('tab', { name: 'Cash flow' }).click();
  await page.getByRole('table', { name: 'Cash flow statement' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Cash flow statement' }));
  expect(t.includes('Net cash from operating activities') && t.includes('Closing cash and cash equivalents'), t);
  await page.getByText('Reconciles to cash').waitFor();
  await page.screenshot({ path: `${SHOTS}/41-cashflow.png` });
});

await step('balance sheet: a line drills into its accounts and the total equals the line', async () => {
  await page.getByRole('tab', { name: 'Balance sheet' }).click();
  await page.getByRole('button', { name: /Drill into Cash and cash equivalents/ }).click();
  await page.getByRole('table', { name: 'Drill-down' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Drill-down' }));
  expect(t.includes('160200') && t.includes('Total (equals the statement line)'), t);
});

await step('comparative balance sheet shows current, prior year and change', async () => {
  await page.getByLabel('Compare with the previous year').check();
  const t = await text(page.getByRole('table', { name: 'Assets' }));
  expect(t.includes('Change') && t.includes('Total assets'), t);
  await page.getByText('Balanced').first().waitFor();
});

await step('comparative profit and loss shows the prior-year column and drills into revenue', async () => {
  await page.getByRole('tab', { name: /profit and loss|Income statement/ }).click();
  const tbl = page.getByRole('table', { name: 'Comparative income statement' });
  await tbl.waitFor();
  expect((await text(tbl)).includes('Prior year'));
  await page.getByRole('button', { name: /Drill into Revenue from operations/ }).click();
  await page.getByRole('table', { name: 'Drill-down' }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Drill-down' }))).includes('410100'));
  await page.screenshot({ path: `${SHOTS}/42-comparative.png` });
});

await step('no uncaught browser errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' || ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
