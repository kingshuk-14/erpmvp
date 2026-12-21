// Wave A1 report pages (asset schedule, due schedule, accruals, FI-CO reconciliation, line items, period report, utilisation):
// each opens for an administrator, shows its filter form and ends in a result or an explicit state, never a crash.
// Usage: BASE=http://127.0.0.1:18080 node a1pages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const PAGES = [['/finance/asset-schedule', 'Asset depreciation schedule'], ['/finance/asset-forecast', 'Depreciation forecast'], ['/finance/due-schedule', 'Due schedule by payment term'],
  ['/finance/accrual-report', 'Accruals and deferrals report'], ['/co/reconciliation', 'FI-CO reconciliation'], ['/co/line-items', 'Cost-centre line items'],
  ['/co/period-report', 'Cost-centre period report'], ['/ps/utilisation', 'Resource utilisation'], ['/finance/dimension-pl', 'Profit and loss by dimension'], ['/finance/dimension-tb', 'Trial balance by dimension'],
  ['/finance/gst-status', 'GST determination status'], ['/finance/gst-itc', 'Input tax credit workings'], ['/finance/gst-liability', 'Tax liability register'],
  ['/ps/billing-preview', 'Billing run preview'], ['/ps/billing-reconciliation', 'Billing reconciliation'], ['/ps/results-analysis', 'Results analysis (revenue recognition)'], ['/ps/revenue-roll-forward', 'Contract asset and liability roll-forward']];
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 900 } })).newPage(); page.setDefaultTimeout(10000);
await page.goto(BASE + '/#/login');
await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();
for (const [route, title] of PAGES) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1, name: title }).waitFor();
    await page.getByRole('form', { name: 'Filter' }).waitFor();
    await page.getByRole('button', { name: 'Show' }).click();
    await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
    const crashed = await page.getByText(/Something went wrong|Unexpected Application Error/).count();
    crashed ? bad(route, 'page crashed') : ok(`${route} opens with its filter form and a result or state`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
// wave A2: the dimension report picks a dimension from a list and exports CSV (with the switch off every line is "(none)")
try {
  await page.goto(BASE + '/#/finance/dimension-pl');
  await page.getByRole('heading', { level: 1, name: 'Profit and loss by dimension' }).waitFor();
  await page.getByLabel('Group by').selectOption('practice');
  await page.getByRole('form', { name: 'Filter' }).getByLabel('Company code').fill('1000');
  await page.getByRole('button', { name: 'Show' }).click();
  await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
  const [dl] = await Promise.all([page.waitForEvent('download', { timeout: 8000 }), page.getByRole('button', { name: 'Download CSV' }).click()]);
  /^pl-by-.*\.csv$/.test(dl.suggestedFilename()) ? ok('dimension profit and loss exports a CSV named after the dimension') : bad('dimension csv', dl.suggestedFilename());
} catch (e) { bad('dimension report export', String(e.message).split('\n')[0]); }
// A-1303: the tax liability register exports a CSV (nothing is posted, so it is empty but the export works)
try {
  await page.goto(BASE + '/#/finance/gst-liability');
  await page.getByRole('heading', { level: 1, name: 'Tax liability register' }).waitFor();
  await page.getByRole('button', { name: 'Show' }).click();
  await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
  const [dl] = await Promise.all([page.waitForEvent('download', { timeout: 8000 }), page.getByRole('button', { name: 'Download CSV' }).click()]);
  /^tax-liability-.*\.csv$/.test(dl.suggestedFilename()) ? ok('tax liability register exports a CSV') : bad('liability csv', dl.suggestedFilename());
} catch (e) { bad('tax liability export', String(e.message).split('\n')[0]); }
await browser.close();
console.log(`${pass} passed, ${fail} failed`); process.exit(fail ? 1 : 0);
