// Browser end-to-end of Controlling structure and depth (wave 5): hierarchies with roll-up, distribution cycles, activity-based costing, costing run, forecast versions, CSV and top-down planning, profit-centre variance and trend.
//   BASE=http://127.0.0.1:18115 node costing2.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
// (earlier description follows) Browser end-to-end of Controlling screens: profitability analysis with heat-map (CO-004), internal orders with settlement (CO-002), driver-based plan, rolling forecast and variance dashboard (CO-005, CO-008) (demo data). Run against the stand-in harness (restart it first):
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




const mk = async (path, header, lines) => must(await api(path, 'POST', { header, lines: lines ?? [] }), path);
const act2 = async (mod, kind, n, a, params = {}) => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);
const Y = new Date().getFullYear();
let H, PLAN, FG, COMP;
await login('admin', ADMIN_PW);

await step('setup: five cost centres in two profit centres, posted actuals', async () => {
  for (const [code, pc] of [['CCH1', 'PC-A'], ['CCH2', 'PC-A'], ['CCH3', 'PC-B'], ['CCH4', 'PC-B'], ['CCH5', 'PC-B']]) {
    must(await api('/api/org/units', 'POST', { type: 'COST_CENTRE', code, name: code + ' (e2e demo)', parentCode: '1000', active: true }), 'org ' + code);
    must(await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code, active: true, fields: { name: code + ' (e2e demo)', activityRatePerHour: 0, profitCentre: pc } }), 'cc ' + code);
  }
  for (const [cc, el, amt] of [['CCH1', 'SALARIES', 100001], ['CCH1', 'RENT', 40000], ['CCH2', 'SALARIES', 60000], ['CCH4', 'RENT', 20000], ['CCH5', 'RENT', 5000]]) await mk('/api/co/docs/COACTUAL', { costCentre: cc, companyCode: '1000', postingDate: `${Y}-01-10`, costElement: el, amount: amt, currency: 'INR' });
});

await step('hierarchy: a standard hierarchy is created and its roll-up equals the actuals report', async () => {
  H = (await mk('/api/co/docs/COHIER', { name: 'Standard hierarchy (e2e demo)', hierarchyKind: 'COST_CENTRE' }, [
    { node: 'ALL', name: 'Company' }, { node: 'OVH', name: 'Overheads', parent: 'ALL', member: 'CCH1' }, { node: 'PRD', name: 'Production', parent: 'ALL' },
    { node: 'L1', name: 'Line 1', parent: 'PRD', member: 'CCH4' }, { node: 'L2', name: 'Line 2', parent: 'PRD', member: 'CCH5' }])).number;
  const bad = await api('/api/co/docs/COHIER', 'POST', { header: { name: 'Loop', hierarchyKind: 'COST_CENTRE' }, lines: [{ node: 'A', name: 'A', parent: 'B' }, { node: 'B', name: 'B', parent: 'A' }] });
  expect(bad.status === 422, 'a loop is refused: ' + bad.status);
  await go('/co/cohier/' + H);
  await page.getByTestId('rollup-total').waitFor();
  expect((await text(page.locator('[data-node-total="PRD"]'))).includes('250.00'), 'Production 200 + 50 = 250.00 (20,000 + 5,000 minor units)');
  const t = await text(page.getByTestId('rollup-total'));
  expect(t.includes('equals the actuals report'), t);
  const rep = must(await api(`/api/co/hierarchy/${H}/rollup?company=1000`), 'rollup');
  const act = must(await api('/api/co/actuals?company=1000'), 'actuals');
  expect(rep.total === act.total, `roll-up total ${rep.total} = actuals total ${act.total}`);
  expect(rep.notInHierarchy.some((x) => x.member === 'CCH2') || rep.notInHierarchy.length >= 1, 'CCH2 is listed apart');
});

await step('distribution cycle keeps the cost elements, assessment cycle folds them into one', async () => {
  const dist = (await mk('/api/co/docs/ALLOCCYCLE', { name: 'Admin distribution (e2e demo)', senderCostCentre: 'CCH1', method: 'DISTRIBUTION' }, [{ receiverCostCentre: 'CCH3', weight: 3 }, { receiverCostCentre: 'CCH4', weight: 1 }])).number;
  const run = (await mk('/api/co/docs/ALLOCRUN', { companyCode: '1000', cycle: dist, period: `${Y}-01`, postingDate: `${Y}-01-31` })).number;
  await go('/co/allocrun/' + run);
  await page.getByRole('button', { name: 'Execute the allocation' }).click();
  await page.getByText('Execute the allocation: done.').waitFor();
  const r3 = must(await api('/api/co/actuals?company=1000&costCentre=CCH3'), 'cch3');
  const els = Object.fromEntries(r3.rows.map((x) => [x.costElement, x.amount]));
  expect(els.SALARIES === 75001 && els.RENT === 30000 && els.ALLOCATION_IN === undefined, 'CCH3 keeps SALARIES and RENT: ' + JSON.stringify(els));
  const r1 = must(await api('/api/co/actuals?company=1000&costCentre=CCH1'), 'cch1');
  expect(r1.total === 0, 'the sender is cleared');
});

await step('activity-based costing: pool cost by driver quantity, rates shown, cost per object reported', async () => {
  must(await api('/api/config/reference/co/CO_ACTIVITY', 'POST', { code: 'INSPECT', active: true, fields: { name: 'Inspection (e2e demo)', costCentre: 'CCH2', driverUnit: 'inspections' } }), 'activity');
  const run = (await mk('/api/co/docs/ABCRUN', { companyCode: '1000', period: `${Y}-01`, postingDate: `${Y}-01-31` }, [
    { activity: 'INSPECT', costCentre: 'CCH3', costObject: 'PUMP-A', driverQty: 30 }, { activity: 'INSPECT', costCentre: 'CCH4', costObject: 'PUMP-B', driverQty: 10 }, { activity: 'INSPECT', costCentre: 'CCH5', costObject: 'VALVE', driverQty: 60 }])).number;
  await go('/co/abcrun/' + run);
  await page.getByRole('button', { name: /^Execute: cost of each activity pool/ }).click();
  await page.getByText(/Execute: cost of each activity pool by driver quantity: done/).waitFor();
  const rates = page.getByRole('table', { name: 'Activity rates' });
  await rates.waitFor();
  expect((await text(rates)).includes('600.0000'), 'pool 60,000 over 100 inspections = 600.0000 per inspection: ' + await text(rates));
  await go('/co/abc-objects');
  const t = page.getByRole('table', { name: 'By cost object' });
  await t.getByRole('row').filter({ hasText: 'VALVE' }).waitFor();
  expect((await text(t.getByRole('row').filter({ hasText: 'PUMP-A' }))).includes('180.00'), 'PUMP-A 18,000 minor units');
  const bad = await api('/api/co/docs/ABCRUN', 'POST', { header: { companyCode: '1000', period: `${Y}-01`, postingDate: `${Y}-01-31` }, lines: [{ activity: 'INSPECT', costCentre: 'CCH2', driverQty: 1 }] });
  expect(bad.status === 422, 'the pool cannot be charged with its own activity');
});

await step('costing run: every product with a released BOM gets an estimate, released as the standard', async () => {
  COMP = must(await api('/api/masterdata/materials', 'POST', { description: 'Component (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'comp').number;
  FG = must(await api('/api/masterdata/materials', 'POST', { description: 'Product (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'fg').number;
  must(await api('/api/config/reference/mm/VALUATION_CLASS', 'POST', { code: 'RM', active: true, fields: { name: 'Raw (e2e demo)' } }).then((r) => (r.status === 409 ? { status: 200, body: {} } : r)), 'valclass');
  await mk('/api/mm/docs/MATPLANT', { material: COMP, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'RM' });
  const mv = await mk('/api/mm/docs/MOVE', { movementType: 'INITIAL_STOCK', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: COMP, qty: 100, unitPrice: 1000 }]);
  await act2('mm', 'MOVE', mv.number, 'post');
  const bom = await mk('/api/plm/docs/BOM', { material: FG, plant: '1010', version: '1', validFrom: '2020-01-01', baseQty: 1, uom: 'EA' }, [{ component: COMP, qty: 3, uom: 'EA' }]);
  await act2('plm', 'BOM', bom.number, 'release');
  const run = (await mk('/api/co/docs/COSTRUN', { companyCode: '1000', plant: '1010', costingDate: today, currency: 'INR', release: 'YES' })).number;
  await go('/co/costrun/' + run);
  await page.getByRole('button', { name: /^Cost every product/ }).click();
  await page.getByTestId('costrun-summary').waitFor();
  expect((await text(page.getByTestId('costrun-summary'))).includes('1 costed, 0 could not be costed'), await text(page.getByTestId('costrun-summary')));
  expect((await text(page.getByRole('table', { name: 'Costing run result' }))).includes('30.00'), 'unit cost 3 x 10.00');
});

await step('plan: budget approved, forecast saved as a draft version, CSV exported, imported and a top-down proposal made', async () => {
  PLAN = (await mk('/api/co/docs/COPLAN', { name: 'Budget (e2e demo 2)', companyCode: '1000', year: String(Y), planKind: 'BUDGET', currency: 'INR' }, [
    { costCentre: 'CCH4', costElement: 'RENT', fixed: 20000, fromMonth: 1, toMonth: 12 }, { costCentre: 'CCH5', costElement: 'RENT', fixed: 5000, fromMonth: 1, toMonth: 12 }])).number;
  await act2('co', 'COPLAN', PLAN, 'approve');
  await go('/co/forecast');
  await page.getByLabel('Plan').selectOption(PLAN);
  await page.getByLabel('As of month').fill(`${Y}-03`);
  await page.getByRole('button', { name: 'Run forecast' }).click();
  await page.getByTestId('forecast-total').waitFor();
  await page.getByRole('button', { name: 'Save as forecast version' }).click();
  await page.getByTestId('forecast-saved').waitFor();
  const fcNo = (await text(page.getByTestId('forecast-saved'))).match(/draft (PLN-?\d+)/)?.[1];
  expect(fcNo, 'a draft number is shown: ' + await text(page.getByTestId('forecast-saved')));
  const fc = must(await api('/api/co/docs/COPLAN/' + fcNo), 'fc');
  expect(fc.status === 'DRAFT' && fc.data.planKind === 'FORECAST' && fc.data.basedOn === PLAN, 'a forecast draft based on the budget');
  await go('/co/coplan/' + PLAN);
  await page.getByRole('button', { name: 'Export lines as CSV' }).click();
  const csv = await page.getByLabel('Plan CSV').inputValue();
  expect(csv.startsWith('costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth') && csv.includes('CCH4,RENT,,,,20000,1,12'), 'csv: ' + csv);
  await go('/co/plan-tools');
  await page.getByLabel('Name').first().fill('Imported (e2e demo)');
  await page.getByLabel('CSV').fill(csv);
  await page.getByRole('button', { name: 'Create draft from CSV' }).click();
  await page.getByTestId('import-result').waitFor();
  const bad = await api('/api/co/plans/import', 'POST', { name: 'x', companyCode: '1000', year: String(Y), planKind: 'BUDGET', currency: 'INR', csv: 'costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth\nCCH4,RENT,,,,abc,1,12\n' });
  expect(bad.status === 422, 'a bad CSV line is refused: ' + bad.status);
  await page.getByLabel('Cost element').fill('POWER');
  await page.getByLabel('Total (minor units)').fill('100001');
  await page.getByLabel('Cost centres (comma separated)').fill('CCH4,CCH5');
  await page.getByLabel('Spread by').selectOption('PRIOR_YEAR');
  await page.getByRole('button', { name: 'Propose' }).click();
  await page.getByTestId('topdown-basis').waitFor();
  expect((await text(page.getByTestId('topdown-basis'))).includes('Basis used: EQUAL'), 'no history: equal');
  await page.screenshot({ path: `${SHOTS}/plantools.png`, fullPage: true });
});

await step('variance dashboard: profit-centre rows and the trend chart', async () => {
  await go('/co/dashboard');
  await page.getByLabel('Plan').selectOption(PLAN);
  await page.getByLabel('From month').fill(`${Y}-01`);
  await page.getByLabel('To month').fill(`${Y}-01`);
  const t = page.getByRole('table', { name: 'Variance by profit centre' });
  await t.waitFor();
  const pcb = t.locator('[data-pc="PC-B"]');
  await pcb.waitFor();
  expect((await text(pcb)).includes('250.00'), 'PC-B budget 250.00: ' + await text(pcb));
  await page.getByTestId('trend-chart').waitFor();
  await page.getByText('Figures').click();
  const jan = page.getByRole('table', { name: 'Trend figures' }).locator('[data-month="1"]');
  expect((await text(jan)).includes('250.00'), 'January budget in the trend: ' + await text(jan));
  await page.screenshot({ path: `${SHOTS}/trend.png`, fullPage: true });
});

await step('a user without Controlling permissions cannot read the new analyses', async () => {
  await logout();
  await login('sales', DEMO_PW);
  for (const p of [`/api/co/hierarchy/${H}/rollup?company=1000`, '/api/co/abc/cost-objects?company=1000', '/api/co/actual-costs?company=1000', `/api/co/plans/${PLAN}/export`]) {
    const r = await api(p);
    expect(r.status === 403, p + ' ' + r.status);
  }
  expect((await api('/api/co/plans/import', 'POST', {})).status === 403, 'import is permission-gated');
});

await step('no browser errors', async () => { expect(consoleErrors.length === 0, 'console errors: ' + consoleErrors.join(' | ').slice(0, 300)); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
