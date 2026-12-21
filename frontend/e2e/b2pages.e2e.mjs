// Wave B2 report pages (PS status report, programme, version comparison; FI balance by period, budget against actual, regrouping, cheque register; CO order report, profitability against ledger,
// actuals export; CRM win/loss, sales credit, ticket analysis, satisfaction, field history) and the Sales billing run and price mass change pages: each opens for an administrator, shows its filter form and ends in a result or an explicit state, never a crash.
// Every switch of this wave is off in the harness, so a page may show "switched off" or an empty result: that is a state, not a failure.
// Wave B2 pages of Materials (MM) and Sourcing (SRC): report pages, document lists of the new kinds and the module navigation, in the same run.
// Usage: BASE=http://127.0.0.1:18080 node b2pages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const PAGES = [['/ps/status-report', 'Project status report'], ['/ps/programme', 'Programme roll-up'], ['/ps/version-compare', 'Project version comparison'], ['/finance/balance-by-period', 'Balance by period'],
  ['/finance/budget-actual', 'G/L budget against actual'], ['/finance/regrouping', 'Regrouping of receivables and payables'], ['/finance/cheque-register', 'Cheque register'],
  ['/co/order-report', 'Internal order report'], ['/co/pa-reconciliation', 'Profitability revenue against the ledger'], ['/co/actuals-export', 'Cost-centre actuals (CSV)'],
  ['/crm/winloss', 'Win/loss analysis'], ['/crm/credit', 'Sales credit by team member'], ['/crm/ticket-analysis', 'Ticket analysis'], ['/crm/csat-report', 'Customer satisfaction'], ['/crm/history', 'Field history']];
const CUSTOM = [['/sd/billing-run', 'Billing due list and collective billing'], ['/sd/mass-change', 'Price mass change']];
const REPORTS = [['/mm/open-orders', 'Open purchase order lines'], ['/mm/overdue', 'Overdue deliveries (expediting list)'], ['/mm/order-history', 'Purchase order history'], ['/mm/spend', 'Purchasing spend'],
  ['/mm/stock-on-date', 'Stock on a key date'], ['/mm/duplicate-vendors', 'Possible duplicate vendors'], ['/mm/change-history', 'Change history'], ['/mm/asn-receipt', 'Receipt draft from a shipping notice'],
  ['/src/dashboard', 'Sourcing dashboard'], ['/src/spend', 'Spend with and without a purchase order'], ['/src/registration-requirements', 'Registration requirements'], ['/src/service-catalogue', 'Services catalogue']];
const LISTS = [['/mm/ses', 'Service entry sheet'], ['/mm/poconf', 'Order confirmation'], ['/mm/invplan', 'Invoicing plan'], ['/src/rfxqa', 'Event question and answer'], ['/src/splitaward', 'Split award'],
  ['/src/bideval', 'Evaluator scoring'], ['/src/attest', 'Attestation'], ['/src/supcar', 'Supplier corrective action']];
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
for (const [route, title] of CUSTOM) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1, name: title }).waitFor();
    const crashed = await page.getByText(/Something went wrong|Unexpected Application Error/).count();
    crashed ? bad(route, 'page crashed') : ok(`${route} opens`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
// the billing run previews without creating anything, and the mass change previews
try {
  await page.goto(BASE + '/#/sd/billing-run');
  await page.getByRole('button', { name: 'Preview the run' }).click();
  await page.getByText('Preview done; nothing was created.').waitFor();
  ok('billing run preview completes');
  await page.goto(BASE + '/#/sd/mass-change');
  await page.getByRole('button', { name: 'Preview' }).click();
  await page.getByText(/Preview done; nothing was changed\.|to change/).first().waitFor();
  ok('price mass change preview completes');
} catch (e) { bad('previews', String(e.message).split('\n')[0]); }
// navigation lists the new pages for an administrator
try {
  await page.goto(BASE + '/#/sd/billing-run');
  for (const n of ['Billing due list and run', 'Price mass change']) await page.getByRole('link', { name: n }).first().waitFor();
  ok('Sales navigation lists the billing run and the price mass change');
} catch (e) { bad('sales navigation', String(e.message).split('\n')[0]); }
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
    crashed ? bad(route, 'page crashed') : h.includes(title.split(' (')[0].slice(0, 12)) ? ok(`${route} opens with its filter form and a result or state`) : bad(route, `unexpected heading "${h}"`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, title] of LISTS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1, name: title }).waitFor();
    await settle();
    (await page.getByText(/Something went wrong|Unexpected Application Error/).count()) ? bad(route, 'page crashed') : ok(`${route} lists ${title.toLowerCase()} documents`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, links] of [['/mm/open-orders', ['Service entry sheets', 'Order confirmations', 'Invoicing plans', 'Purchasing spend', 'Duplicate vendors']],
  ['/src/dashboard', ['Sourcing dashboard', 'Spend incl. non-PO invoices', 'Split awards', 'Attestations (NDA, COI)', 'Supplier corrective actions']]]) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    for (const n of links) await page.getByRole('link', { name: n }).first().waitFor();
    ok(`${route.split('/')[1]} navigation lists the wave B2 pages`);
  } catch (e) { bad(`${route} navigation`, String(e.message).split('\n')[0]); }
}
await browser.close();
console.log(`${pass} passed, ${fail} failed`); process.exit(fail ? 1 : 0);
