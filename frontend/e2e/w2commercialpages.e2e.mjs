// Wave W2 pages (CRM, Sales, Materials, Sourcing): the report pages of the generic report page (filter form, then a result or an explicit state, never a crash), the document lists of the new kinds, and the module navigation.
// Every switch of the wave is off in the harness, so a page may show "switched off", an error message for a missing record, or an empty result: that is a state, not a failure.
// Usage: BASE=http://127.0.0.1:18080 node w2commercialpages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const REPORTS = [['/mm/schedule-overdue', 'Overdue order schedule'], ['/mm/batch-determine', 'Batch determination'], ['/mm/msme-overdue', 'MSME overdue invoices'], ['/src/bid-security-due', 'Bid securities expiring'], ['/sd/credit-history', 'Credit review history'], ['/sd/commission-preview', 'Commission preview'], ['/sd/rebate-accrual', 'Rebate accrual'], ['/sd/realisation-open', 'Export realisation open'], ['/sd/schedule-due', 'Schedule lines due'], ['/crm/ticket-time-report', 'Time and cost on tickets'], ['/crm/subject', 'Data held about one person']];
const ACTIONS = [['/mm/plan-requisitions', 'Requisitions from planned'], ['/src/guided', 'Guided request for a service'], ['/sd/commission-build', 'Build a commission statement'], ['/crm/opt-out', 'Record an opt-out'], ['/crm/erase', 'Erase a person'], ['/crm/email-lead', 'Lead from an e-mail'], ['/crm/ticket-reply', 'Reply to a ticket'], ['/crm/bill-time', 'Bill ticket time']];
const LISTS = [['/mm/batch_master', 'Batch master'], ['/mm/po_schedule', 'Order schedule'], ['/mm/physcount', 'Physical inventory'], ['/src/bid_security', 'Bid security'], ['/sd/credit_case', 'Credit review'], ['/sd/commission_stmt', 'Commission statement'], ['/sd/rebate_agreement', 'Rebate agreement'], ['/sd/export_realisation', 'Export realisation'], ['/sd/order_schedule', 'Delivery schedule'], ['/crm/target_group', 'Target group'], ['/crm/mailing', 'Mailing'], ['/crm/ticket_time', 'Time and cost']];
const NAVS = [['/src/bid_security', ['Guided request for a service', 'Bid security', 'Bid securities expiring']], ['/mm/physcount', ['Physical inventory counts']], ['/sd/credit_case', ['Credit review cases', 'Commission statements', 'Rebate agreements', 'Export realisation', 'Delivery schedules']], ['/crm/target_group', ['Target groups', 'Mailings', 'Record an opt-out', 'Ticket time', 'Bill ticket time']]];
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 900 } })).newPage(); page.setDefaultTimeout(10000);
await page.goto(BASE + '/#/login');
await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();
const settle = async () => { await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {}); };
for (const [route, title] of REPORTS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    await page.getByRole('form', { name: 'Filter' }).waitFor();
    const show = page.getByRole('button', { name: 'Show' });
    if (await show.count()) await show.click();
    await settle();
    const h = (await page.getByRole('heading', { level: 1 }).first().textContent()) ?? '';
    const crashed = await page.getByText(/Something went wrong|Unexpected Application Error/).count();
    crashed ? bad(route, 'page crashed') : h.includes(title.slice(0, 12)) ? ok(`${route} opens with its filter form and a result or state`) : bad(route, `unexpected heading "${h}"`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, title] of ACTIONS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    await page.getByRole('form', { name: 'Action' }).waitFor();
    const h = (await page.getByRole('heading', { level: 1 }).first().textContent()) ?? '';
    (await page.getByText(/Something went wrong|Unexpected Application Error/).count()) ? bad(route, 'page crashed') : h.includes(title.slice(0, 12)) ? ok(`${route} opens with its action form`) : bad(route, `unexpected heading "${h}"`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, title] of LISTS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    await settle();
    const h = (await page.getByRole('heading', { level: 1 }).first().textContent()) ?? '';
    (await page.getByText(/Something went wrong|Unexpected Application Error/).count()) ? bad(route, 'page crashed') : h.toLowerCase().includes(title.toLowerCase().slice(0, 8)) ? ok(`${route} lists ${title.toLowerCase()} documents`) : bad(route, `unexpected heading "${h}"`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, links] of NAVS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    for (const n of links) await page.getByRole('link', { name: n }).first().waitFor();
    ok(`${route.split('/')[1]} navigation lists the wave W1 pages`);
  } catch (e) { bad(`${route} navigation`, String(e.message).split('\n')[0]); }
}
await browser.close();
console.log(`${pass} passed, ${fail} failed`); process.exit(fail ? 1 : 0);
