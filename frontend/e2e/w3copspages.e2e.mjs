// Wave W3 Controlling and Project System pages: the report pages of the generic report page (filter form, then a result or an explicit state, never a crash), the action pages, the document lists of the new kinds and the module navigation.
// Every switch of the wave is off in the harness, so a page may show "switched off", an error message for a missing record, or an empty result: that is a state, not a failure.
// Usage: BASE=http://127.0.0.1:18080 node w3copspages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const REPORTS = [['/co/overhead-preview', 'Overhead to charge'], ['/co/estimate-components', 'Cost components of an estimate'], ['/co/payroll-preview', 'Payroll cost to transfer'], ['/co/wip-preview', 'Work in progress of internal orders'], ['/co/price-change-preview', 'Standard price change on stock'], ['/co/ic-proposal', 'Intercompany recharge proposal'], ['/co/pa-report', 'Profitability analysis by operating concern'],
  ['/ps/settlement-report', 'Settlement of a project'], ['/ps/overhead-preview', 'Project overhead to charge'], ['/ps/cross-recharge', 'Labour of other companies on a project'], ['/ps/fx-result', 'Project result in a second currency']];
const ACTIONS = [['/co/pa-transfer', 'Transfer facts to an operating concern'], ['/co/hierarchy-copy', 'Copy a hierarchy'], ['/co/hierarchy-mass-change', 'Change many nodes of a hierarchy'], ['/ps/cross-recharge-draft', 'Draft intercompany recharges from project labour']];
const LISTS = [['/co/co_overhead_run', 'Overhead run'], ['/co/co_payroll_cost', 'Payroll cost transfer'], ['/co/co_wip_run', 'WIP run'], ['/co/co_price_change', 'Standard price change'], ['/co/co_ic_recharge', 'Intercompany recharge'], ['/co/copa_line', 'Profitability line'], ['/ps/pssettlement', 'Project settlement'], ['/ps/ps_overhead', 'Project overhead run']];
const NAVS = [['/co/actuals', ['Overhead to charge', 'Work in progress of orders', 'Payroll cost to transfer', 'Copy a hierarchy', 'Standard price change on stock']], ['/ps/portfolio', ['Settlement of a project', 'Project overhead to charge', 'Labour of other companies', 'Project result in a second currency']]];
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 900 } })).newPage(); page.setDefaultTimeout(10000);
await page.goto(BASE + '/#/login');
await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();
const settle = async () => { await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {}); };
const crashed = () => page.getByText(/Something went wrong|Unexpected Application Error/).count();
for (const [route, title] of REPORTS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    await page.getByRole('form', { name: 'Filter' }).waitFor();
    const show = page.getByRole('button', { name: 'Show' });
    if (await show.count()) await show.click();
    await settle();
    const h = (await page.getByRole('heading', { level: 1 }).first().textContent()) ?? '';
    (await crashed()) ? bad(route, 'page crashed') : h.includes(title.slice(0, 12)) ? ok(`${route} opens with its filter form and a result or state`) : bad(route, `unexpected heading "${h}"`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, title] of ACTIONS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    await page.getByRole('form', { name: 'Action' }).waitFor();
    const h = (await page.getByRole('heading', { level: 1 }).first().textContent()) ?? '';
    (await crashed()) ? bad(route, 'page crashed') : h.includes(title.slice(0, 12)) ? ok(`${route} opens with its action form`) : bad(route, `unexpected heading "${h}"`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, title] of LISTS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    await settle();
    const h = (await page.getByRole('heading', { level: 1 }).first().textContent()) ?? '';
    (await crashed()) ? bad(route, 'page crashed') : h.toLowerCase().includes(title.toLowerCase().slice(0, 8)) ? ok(`${route} lists ${title.toLowerCase()} documents`) : bad(route, `unexpected heading "${h}"`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, links] of NAVS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    for (const n of links) await page.getByRole('link', { name: n }).first().waitFor();
    ok(`${route.split('/')[1]} navigation lists the wave W3 Controlling and Project pages`);
  } catch (e) { bad(`${route} navigation`, String(e.message).split('\n')[0]); }
}
await browser.close();
console.log(`${pass} passed, ${fail} failed`); process.exit(fail ? 1 : 0);
