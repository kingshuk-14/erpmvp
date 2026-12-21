// Wave W4 pages (Plant Maintenance, Product Lifecycle, Warehouse): the report pages of the generic report page (filter form, then a result or an explicit state, never a crash), the document lists of the new kinds, and the module navigation.
// Every switch of the wave is off in the harness, so a page may show "switched off", an error message for a missing record, or an empty result: that is a state, not a failure.
// Usage: BASE=http://127.0.0.1:18080 node w4pages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const REPORTS = [['/pm/kpis', 'Maintenance key figures'], ['/pm/failure-analysis', 'Failure analysis'], ['/pm/overdue-notifications', 'Overdue notifications'], ['/pm/cost-compare', 'Planned against actual cost'], ['/pm/where-used', 'Where a spare part is used'], ['/pm/equipment-search', 'Equipment search'], ['/pm/equipment-history', 'Equipment history'], ['/pm/capacity', 'Maintenance capacity'], ['/plm/explosion', 'Bill of material explosion'], ['/plm/where-used-all', 'Where used'], ['/plm/compare', 'Compare two bills'], ['/plm/lead-time', 'Routing lead time'], ['/plm/doc-search', 'Document search'], ['/plm/doc-links', 'Document links'], ['/wm/reconciliation', 'Warehouse and inventory'], ['/wm/monitor', 'Warehouse monitor'], ['/wm/count-due', 'Bins due for counting'], ['/wm/kpis', 'Warehouse key figures']];
const ACTIONS = [['/pm/settle-run', 'Settle completed maintenance'], ['/plm/bom-copy', 'Copy a bill of material'], ['/plm/bom-mass-replace', 'Replace a component']];
const LISTS = [['/pm/tasklist', 'Task lists'], ['/pm/equipbom', 'Equipment bill'], ['/pm/measpoint', 'Measuring points'], ['/pm/measdoc', 'Measurement documents'], ['/plm/doclink', 'Document link'], ['/wm/transfer_req', 'Transfer requirement'], ['/wm/loading', 'Loading']];
const NAVS = [['/pm/tasklist', ['Maintenance key figures', 'Settle completed orders', 'Task lists']], ['/plm/doclink', ['BOM explosion', 'Copy a BOM', 'Document search']], ['/wm/loading', ['Inventory reconciliation', 'Warehouse monitor', 'Transfer requirements']]];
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
    ok(`${route.split('/')[1]} navigation lists the wave W4 pages`);
  } catch (e) { bad(`${route} navigation`, String(e.message).split('\n')[0]); }
}
await browser.close();
console.log(`${pass} passed, ${fail} failed`); process.exit(fail ? 1 : 0);
