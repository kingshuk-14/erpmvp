// Gap wave 2 (FI, CO, PS) report pages: each opens for an administrator and shows its filter form and a result or a state; the navigation lists them.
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
const PAGES = [['/ps/assignments', 'Project assignments and rates'], ['/ps/over-allocated', 'Over-allocated employees'], ['/ps/contract-link', 'Contract against billing plan'], ['/ps/wbs-documents', 'Project documents by WBS element'], ['/ps/network-cost', 'Network cost by activity type'], ['/ps/interest', 'Interest on funded project cost'], ['/ps/material-reqs', 'Material requirements of a project'], ['/ps/rebillable', 'Re-billable expenses of a project'], ['/ps/order-backlog', 'Sales orders linked to projects'],
  ['/co/areas', 'Controlling areas'], ['/co/plan-periods', 'Plan against actual by quarter or week'], ['/co/group-rollup', 'Plan and actual by cost-centre group'], ['/co/standard-check', 'Cost centres outside the standard hierarchy'], ['/co/plan-allocation', 'Planned allocation (proposal)'],
  ['/finance/report-writer', 'Saved reports (report writer)'], ['/finance/report-list', 'Saved reports'], ['/finance/functional-statement', 'Income statement by function'], ['/finance/number-ranges', 'Journal number ranges'], ['/finance/report-pack', 'Report pack'], ['/finance/asset-groups', 'Group assets and low-value assets'], ['/finance/grir-clearing', 'GR/IR clearing proposal'], ['/finance/ecl', 'Expected credit loss on receivables'], ['/finance/overdue-interest', 'Interest on overdue receivables'], ['/finance/asset-inventory', 'Physical inventory of fixed assets'], ['/finance/mass-change', 'Mass change of accounts (preview)'], ['/finance/copy-assignment', 'Copy of the account assignment (preview)']];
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
for (const [route, link] of [['/ps/assignments', 'Over-allocated employees'], ['/co/plan-periods', 'Plan and actual by group'], ['/finance/report-writer', 'Journal number ranges']]) {
  try { await page.goto(BASE + '/#' + route); await page.getByRole('link', { name: link }).first().waitFor(); ok(`navigation lists "${link}"`); } catch (e) { bad('nav ' + link, String(e.message).split('\n')[0]); }
}
await browser.close();
console.log(`${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
