// Wave W3 pages (CRM, Sales, Materials, Sourcing): the report pages of the generic report page (filter form, then a result or an explicit state, never a crash), the document lists of the new kinds, and the module navigation.
// Every switch of the wave is off in the harness, so a page may show "switched off", an error message for a missing record, or an empty result: that is a state, not a failure.
// Usage: BASE=http://127.0.0.1:18080 node w3commercialpages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const REPORTS = [['/sd/shortage', 'Stock shortage list'], ['/sd/packing-list', 'Packing list of a delivery'], ['/sd/billing-groups', 'Deliveries that could be billed together'], ['/sd/serial-trace', 'Serial number trace'], ['/mm/outline-consumption', 'Outline agreement consumption'], ['/src/optimise-exact', 'Exact award optimiser'], ['/src/bid-history', 'Bid history of a supplier']];
const ACTIONS = [['/sd/copy', 'Copy a sales document'], ['/sd/variant-check', 'Check a variant configuration']];
const LISTS = [['/sd/packing', 'Packing'], ['/sd/sched_agreement', 'Scheduling agreements'], ['/sd/down_payment', 'Down payment requests'], ['/mm/outline_agreement', 'Outline agreements'], ['/mm/cat_movement', 'Catalogue movements'], ['/mm/revaluation', 'Revaluation and provisions'], ['/mm/receipt_cost', 'Landed cost on receipts'], ['/mm/open_grir_load', 'Opening GR/IR load'], ['/src/supplier_change', 'Supplier change requests']];
const NAVS = [['/sd/packing', ['Copy a sales document', 'Stock shortage list', 'Scheduling agreements', 'Down payment requests']], ['/mm/outline_agreement', ['Outline agreements', 'Catalogue movements', 'Revaluation and provisions']], ['/src/supplier_change', ['Exact award optimiser', 'Supplier change requests']]];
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
    ok(`${route.split('/')[1]} navigation lists the wave W3 pages`);
  } catch (e) { bad(`${route} navigation`, String(e.message).split('\n')[0]); }
}
await browser.close();
console.log(`${pass} passed, ${fail} failed`); process.exit(fail ? 1 : 0);
