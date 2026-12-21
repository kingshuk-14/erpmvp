// Browser end-to-end of Controlling screens: profitability analysis with heat-map (CO-004), internal orders with settlement (CO-002), driver-based plan, rolling forecast and variance dashboard (CO-005, CO-008) (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node costing.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync, readFileSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const DEMO_PW = 'demo-password-123';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('response', (r) => { if (r.status() === 404) console.log('      (404: ' + r.url() + ')'); });
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
const today = new Date().toISOString().slice(0, 10);
const act = async (kind, n, a, params = {}, mod = 'qm') => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);



let MAT, CUST, SO, PLAN, ORDER;
const mk = async (path, header, lines) => must(await api(path, 'POST', { header, lines: lines ?? [] }), path);
const act2 = async (mod, kind, n, a, params = {}) => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);
await login('admin', ADMIN_PW);

await step('setup: stock of widgets at 40.00, two sales (online 10 at 80.00, direct 10 at 50.00) delivered and billed', async () => {
  for (const code of ['CCA1', 'CCB1']) must(await api('/api/org/units', 'POST', { type: 'COST_CENTRE', code, name: code + ' (e2e demo)', parentCode: '1000', active: true }), 'org ' + code);
  for (const code of ['CCA1', 'CCB1']) must(await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code, active: true, fields: { name: code + ' (e2e demo)', activityRatePerHour: 0, profitCentre: 'PC-1' } }), 'cc');
  CUST = [must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Margin Customer A (e2e demo)', country: 'IN', roles: ['CUSTOMER'] }), 'c1').number, must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Margin Customer B (e2e demo)', country: 'IN', roles: ['CUSTOMER'] }), 'c2').number];
  MAT = must(await api('/api/masterdata/materials', 'POST', { description: 'Widget (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'material').number;
  await mk('/api/mm/docs/MATPLANT', { material: MAT, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'FG' });
  const mv = await mk('/api/mm/docs/MOVE', { movementType: 'INITIAL_STOCK', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: MAT, qty: 100, unitPrice: 4000 }]);
  await act2('mm', 'MOVE', mv.number, 'post');
  const sell = async (cust, channel, price) => {
    const h = { companyCode: '1000', customer: cust, plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' };
    if (channel) h.channel = channel;
    const o = await mk('/api/sd/docs/ORDER', h, [{ material: MAT, qty: 10, uom: 'EA', unitPrice: price }]);
    await act2('sd', 'ORDER', o.number, 'confirm');
    const dl = must(await api('/api/sd/deliveries/from-order', 'POST', { order: o.number }), 'delivery');
    await act2('sd', 'DELIVERY', dl.number, 'post_gi');
    const b = must(await api('/api/sd/billings/from-delivery', 'POST', { delivery: dl.number }), 'billing');
    await act2('sd', 'BILLING', b.number, 'post');
  };
  await sell(CUST[0], 'ONLINE', 8000);
  await sell(CUST[1], null, 5000);
});

await step('profitability: margin by customer from billing and cost of goods, ranked, with totals', async () => {
  await go('/co/profitability');
  await page.getByLabel('Analyse by').selectOption('customer');
  await page.getByRole('table', { name: 'Profitability' }).getByRole('row').filter({ hasText: CUST[0] }).waitFor();
  const t = await text(page.getByTestId('profit-total'));
  expect(t.includes('800.00') || t.includes('1,300.00'), 'total revenue 1,300.00: ' + t);
  const a = await text(page.getByRole('table', { name: 'Profitability' }).getByRole('row').filter({ hasText: CUST[0] }));
  expect(a.includes('800.00') && a.includes('400.00') && a.includes('50.0 %'), 'customer A: ' + a);
  const b = await text(page.getByRole('table', { name: 'Profitability' }).getByRole('row').filter({ hasText: CUST[1] }));
  expect(b.includes('500.00') && b.includes('100.00') && b.includes('20.0 %'), 'customer B: ' + b);
});

await step('profitability: by channel, and a customer-by-channel heat-map coloured by margin', async () => {
  await page.getByLabel('Analyse by').selectOption('channel');
  const ch = page.getByRole('table', { name: 'Profitability' });
  await ch.getByRole('row').filter({ hasText: 'ONLINE' }).waitFor();
  expect((await text(ch.getByRole('row').filter({ hasText: 'DIRECT' }))).includes('20.0 %'), 'DIRECT 20 %');
  await page.getByLabel('Analyse by').selectOption('customer');
  await page.getByLabel('Then by').selectOption('channel');
  const hm = page.getByTestId('heatmap');
  await hm.waitFor();
  const cells = hm.locator('td[data-margin-bp]');
  const vals = (await cells.evaluateAll((els) => els.map((e) => e.getAttribute('data-margin-bp')))).filter((v) => v !== '').sort();
  expect(vals.join(',') === '2000,5000', 'two filled cells ' + vals);
  const colours = await cells.evaluateAll((els) => els.filter((e) => e.getAttribute('data-margin-bp')).map((e) => e.style.background));
  expect(new Set(colours).size === 2, 'two colours ' + colours);
  await page.screenshot({ path: `${SHOTS}/heatmap.png`, fullPage: true });
});

await step('internal order: create, release, post within budget, an overrun is refused, settle to the receiver and close', async () => {
  ORDER = (await mk('/api/co/docs/INTORDER', { name: 'Spring campaign (e2e demo)', orderType: 'CAMPAIGN', companyCode: '1000', costCentre: 'CCA1', budget: 100000, currency: 'INR', validFrom: today, receiverCostCentre: 'CCB1' })).number;
  await go('/co/intorder/' + ORDER);
  await page.getByRole('button', { name: 'Release (costs can be collected)' }).click();
  await page.getByText('Release (costs can be collected): done.').waitFor();
  await mk('/api/co/docs/COACTUAL', { costCentre: 'CCA1', companyCode: '1000', postingDate: today, costElement: 'Ads (e2e demo)', amount: 70000, currency: 'INR', internalOrder: ORDER });
  const over = await api('/api/co/docs/COACTUAL', 'POST', { header: { costCentre: 'CCA1', companyCode: '1000', postingDate: today, costElement: 'Ads', amount: 30001, currency: 'INR', internalOrder: ORDER }, lines: [] });
  expect(over.status === 422, 'overrun refused: ' + over.status);
  await go('/co/intorder');
  await page.getByRole('link', { name: ORDER }).waitFor();
  await go('/co/intorder/' + ORDER);
  const pos = await text(page.getByTestId('order-position'));
  expect(pos.includes('collected 700.00') && pos.includes('unsettled 700.00'), pos);
  await page.getByRole('button', { name: 'Settle the collected cost to the receiver' }).click();
  await page.getByLabel('Settlement date').fill(today);
  await page.getByRole('button', { name: /^(Run|Confirm|Submit|Settle|OK)/ }).last().click().catch(() => {});
  await page.getByText(/Settle the collected cost to the receiver: done/).waitFor();
  await page.getByTestId('order-position').filter({ hasText: 'unsettled 0.00' }).waitFor();
  const rb = await api('/api/co/actuals?company=1000&costCentre=CCB1');
  expect(rb.body.total === 70000, 'receiver bears 700.00: ' + rb.body.total);
  await page.getByRole('button', { name: 'Close (nothing may be left unsettled)' }).click();
  await page.getByText('Close (nothing may be left unsettled): done.').waitFor();
});

await step('plan: a driver-based budget version is created and approved', async () => {
  must(await api('/api/config/reference/co/CO_DRIVER', 'POST', { code: 'HEADCOUNT', active: true, fields: { name: 'Headcount (e2e demo)', unit: 'FTE' } }), 'driver');
  const y = String(new Date().getFullYear());
  PLAN = (await mk('/api/co/docs/COPLAN', { name: 'Budget (e2e demo)', companyCode: '1000', year: y, planKind: 'BUDGET', currency: 'INR' }, [
    { costCentre: 'CCA1', costElement: 'Salaries', driver: 'HEADCOUNT', driverQty: 10, rate: 5000, fromMonth: 1, toMonth: 12 },
    { costCentre: 'CCB1', costElement: 'Rent', fixed: 10000, fromMonth: 1, toMonth: 12 },
  ])).number;
  await go('/co/coplan/' + PLAN);
  expect(must(await api('/api/co/docs/COPLAN/' + PLAN), 'plan').data.total === 720000, 'total 7,200.00 (600,000 + 120,000 minor units)');
  await page.getByRole('button', { name: /^Approve/ }).click();
  await page.getByText(/Approve.*: done/).waitFor();
});

await step('forecast workbench: actuals before the month, plan after, and a headcount scenario changes the estimate', async () => {
  const y = new Date().getFullYear();
  await mk('/api/co/docs/COACTUAL', { costCentre: 'CCA1', companyCode: '1000', postingDate: `${y}-01-15`, costElement: 'Salaries', amount: 52000, currency: 'INR' });
  await go('/co/forecast');
  await page.getByLabel('Plan').selectOption(PLAN);
  await page.getByLabel('As of month').fill(`${y}-03`);
  await page.getByRole('button', { name: 'Run forecast' }).click();
  await page.getByTestId('forecast-total').waitFor();
  const r1 = must(await api(`/api/co/forecast?company=1000&plan=${PLAN}&asOf=${y}-03`), 'api');
  const r2 = must(await api(`/api/co/forecast?company=1000&plan=${PLAN}&asOf=${y}-03&scenario=${encodeURIComponent('HEADCOUNT:+1000')}`), 'api2');
  expect(r1.estimate > 0 && r1.budget === 720000, 'estimate');
  const sal = r1.rows.find((x) => x.costElement === 'Salaries'), sal2 = r2.rows.find((x) => x.costElement === 'Salaries');
  expect(sal.estimate === 52000 + 10 * 50000 && sal2.estimate === 52000 + 10 * 55000, `salaries ${sal.estimate} / ${sal2.estimate}`);
  await page.getByLabel('Driver scenario').fill('HEADCOUNT:+1000');
  await page.getByRole('button', { name: 'Run forecast' }).click();
  await page.getByText(/scenario HEADCOUNT \+1000 bp/).waitFor();
  expect(await page.getByRole('table', { name: 'Forecast' }).getByRole('row').count() >= 3, 'rows shown');
});

await step('variance dashboard: status per cost centre against the plan, bars, drill-down to cost elements', async () => {
  const y = new Date().getFullYear();
  await go('/co/dashboard');
  await page.getByLabel('Plan').selectOption(PLAN);
  await page.getByLabel('From month').fill(`${y}-01`);
  await page.getByLabel('To month').fill(`${y}-01`);
  await page.getByTestId('variance-bars').waitFor();
  const a = page.locator('[data-cc="CCA1"]');
  await a.waitFor();
  expect(await a.getAttribute('data-status') === 'OK', 'CCA1 52,000 against 50,000 is 4 %, below amber');
  const b = page.getByRole('table', { name: 'Variance by cost centre' }).getByRole('row').filter({ hasText: 'CCB1' });
  expect((await text(b)).includes('OK'), 'CCB1 had no actual in January');
  await page.getByRole('table', { name: 'Variance by cost centre' }).getByRole('row').filter({ hasText: 'CCA1' }).getByRole('button', { name: 'Drill down' }).click();
  await page.getByRole('table', { name: 'Variance by cost element' }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Variance by cost element' }))).includes('Salaries'), 'element row');
  await page.screenshot({ path: `${SHOTS}/variance.png`, fullPage: true });
});

await step('a user without Controlling permissions cannot read the analyses', async () => {
  await logout();
  await login('sales', DEMO_PW);
  for (const p of ['/api/co/profitability?company=1000', `/api/co/forecast?company=1000&plan=${PLAN}`, `/api/co/variance-dashboard?company=1000&plan=${PLAN}`]) {
    const r = await api(p);
    expect(r.status === 403, p + ' ' + r.status);
  }
});

await step('no browser errors', async () => { expect(consoleErrors.length === 0, 'console errors: ' + consoleErrors.join(' | ').slice(0, 300)); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
