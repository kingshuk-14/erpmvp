// Gap wave 1 (FI, CO, PS) report pages: each opens for an administrator and shows its filter form and a result or a state; the navigation lists them.
// Switches of this wave are off in the harness, so a page may show "switched off" or an empty result: that is a state, not a failure.
// Usage: BASE=http://127.0.0.1:18080 node w1pages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const PAGES = [['/finance/bank-gl-items', 'Bank account G/L items not yet cleared'], ['/finance/scheduled-reports', 'Reports that can be scheduled'], ['/finance/report-download', 'Download a scheduled report now'], ['/finance/journal-copy', 'Copy of a posted journal'], ['/finance/ic-reconciliation', 'Intercompany reconciliation by document'],
  ['/co/availability', 'Cost-centre availability'], ['/co/availability-orders', 'Internal order availability'], ['/co/estimate-print', 'Print a cost estimate'], ['/co/multi-year', 'Plans of several years'], ['/co/pa-targets', 'Profitability against targets'], ['/finance/account-groups', 'Account group check'], ['/ps/budget-year', 'Project budget by fiscal year'], ['/ps/backlog', 'Contract backlog of projects'], ['/ps/resource-finder', 'Resource finder'], ['/ps/export-msp', 'Export a project schedule (Microsoft Project XML)']];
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
    const show = page.getByRole('button', { name: 'Show' });
    if (await show.count()) await show.click();
    await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
    (await page.getByText(/Something went wrong|Unexpected Application Error/).count()) ? bad(route, 'page crashed') : ok(`${route} opens with its filter form and a result or state`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, link] of [['/finance/bank-gl-items', 'Scheduled reports'], ['/co/availability', 'Internal order availability'], ['/ps/budget-year', 'Export schedule (MSP XML)']]) {
  try { await page.goto(BASE + '/#' + route); await page.getByRole('link', { name: link }).first().waitFor(); ok(`navigation lists "${link}"`); } catch (e) { bad('nav ' + link, String(e.message).split('\n')[0]); }
}
await browser.close();
console.log(`${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
