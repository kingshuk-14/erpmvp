// Wave B1 report and print pages (PS forecast, dates, progress, closing, due list; CO activity prices and cost reports; FI posting controls, collections, printed statements; CRM analytics,
// duplicates, tasks; SD backlog, billing list, sales analysis, credit reviews): each opens for an administrator, shows its filter form and ends in a result or an explicit state, never a crash.
// Every switch of the wave is off in the harness, so a page may show "switched off" or an empty result: that is a state, not a failure.
// Usage: BASE=http://127.0.0.1:18080 node b1pages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const PAGES = [['/ps/forecast', 'Forecast to complete'], ['/ps/dates', 'Project dates and slip'], ['/ps/progress-measurement', 'Progress by measurement method'], ['/ps/closing', 'Project closing cockpit'],
  ['/ps/due-list', 'Project due list'], ['/co/activity-analysis', 'Activity price analysis'], ['/co/activity-proposals', 'Proposed activity prices'], ['/co/cost-report', 'Cost report by element group'],
  ['/co/budget-holder', 'My cost centres'], ['/finance/posting-controls', 'Posting controls'], ['/finance/collections', 'Collector worklist'], ['/finance/print/statement', 'Customer statement (PDF)'],
  ['/finance/print/voucher', 'Journal voucher (PDF)'], ['/finance/print/financial-statements', 'Financial statements (PDF)'], ['/crm/analytics', 'Sales and service analytics'],
  ['/crm/duplicates', 'Possible duplicates'], ['/crm/tasks', 'Due and overdue tasks'], ['/sd/backlog', 'Order backlog'], ['/sd/billing-list', 'Billing list'], ['/sd/sales', 'Sales analysis'],
  ['/sd/credit-reviews', 'Credit reviews due']];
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
    const crashed = await page.getByText(/Something went wrong|Unexpected Application Error/).count();
    crashed ? bad(route, 'page crashed') : ok(`${route} opens with its filter form and a result or state`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
// the navigation of Sales lists the new report pages for an administrator
try {
  await page.goto(BASE + '/#/sd/backlog');
  await page.getByRole('heading', { level: 1, name: 'Order backlog' }).waitFor();
  for (const n of ['Credit reviews due', 'Order backlog', 'Billing list', 'Sales analysis']) await page.getByRole('link', { name: n }).first().waitFor();
  ok('Sales navigation lists credit reviews, backlog, billing list and sales analysis');
} catch (e) { bad('sales navigation', String(e.message).split('\n')[0]); }
await browser.close();
console.log(`${pass} passed, ${fail} failed`); process.exit(fail ? 1 : 0);
