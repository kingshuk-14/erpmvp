// Browser end-to-end of wave 5 (operations close): PP planning depth (lead times, horizon, master schedule, calendar, labour limits, backward scheduling, sequencing) and the other wave 5 screens. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node wave5.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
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
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 404|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = async (path) => { await page.goto(BASE + '/#/pp/overview'); await page.goto(BASE + '/#' + path); };   // bounce so the page remounts and re-reads data written through the API
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
const today = new Date().toISOString().slice(0, 10);
const act = async (kind, n, a, params = {}, mod = 'plm') => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);




const ref = async (module, kind, code, data) => must(await api(`/api/config/reference/${module}/${kind}`, 'POST', { code, active: true, fields: data }), `${kind} ${code}`);
let FG, A, B;
await login('admin', ADMIN_PW);
await step('PP setup: product with BOM and routing, lead times and a plant holiday in the Admin Console data', async () => {
  const mat = async (d) => must(await api('/api/masterdata/materials', 'POST', { description: d + ' (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), d).number;
  FG = await mat('Gearbox'); A = await mat('Casing'); B = await mat('Bearing');
  const bom = must(await api('/api/plm/docs/BOM', 'POST', { header: { material: FG, plant: '1010', version: '1', validFrom: '2026-01-01', baseQty: 1, uom: 'EA' }, lines: [{ component: A, qty: 1, uom: 'EA' }, { component: B, qty: 2, uom: 'EA' }] }), 'bom');
  await act('BOM', bom.number, 'release');
  const rt = must(await api('/api/plm/docs/ROUTING', 'POST', { header: { material: FG, plant: '1010', version: '1', validFrom: '2026-01-01' }, lines: [{ operation: 10, workCentre: 'WC-ASSEMBLY', description: 'Assemble', setupMinutes: 30, runMinutes: 2 }] }), 'rt');
  await act('ROUTING', rt.number, 'release');
  await ref('pp', 'MRP_PARAM', FG, { name: 'Gearbox (e2e demo)', leadTimeDays: 3 });
  await ref('pp', 'MRP_PARAM', A, { name: 'Casing (e2e demo)', safetyStock: 20, leadTimeDays: 2 });
  await ref('pp', 'SHOP_HOLIDAY', '1010-2031-12-09', { plant: '1010', date: '2031-12-09', name: 'Holiday (e2e demo)' });
});
await step('MRP: demand beyond the planning horizon is left out; with a longer horizon the planned order is dated by lead time on the plant calendar', async () => {
  const cust = { number: 'BP00000003' };
  const so = must(await api('/api/sd/docs/ORDER', 'POST', { header: { companyCode: '1000', customer: cust.number, plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR', requestedDate: '2031-12-15' }, lines: [{ material: FG, qty: 4, uom: 'EA', unitPrice: 1000 }] }), 'so');
  await act('ORDER', so.number, 'confirm', {}, 'sd');
  await go('/pp/mrp');
  await page.getByLabel('Planning horizon').fill('30');
  await page.getByRole('button', { name: 'Run MRP' }).click();
  await page.getByRole('heading', { name: /MRP run MR-/ }).waitFor();
  const t1 = await text(page.locator('.content'));
  expect(t1.includes('planning horizon'), 'the note about the horizon: ' + t1.slice(0, 400));
  await go('/pp/mrp');
  await page.getByRole('button', { name: 'Run MRP' }).click();
  await page.getByRole('heading', { name: /MRP run MR-/ }).waitFor();
  const runs = must(await api('/api/pp/docs/MRPRUN'), 'runs'), run = runs.sort((x, y) => y.id - x.id)[0];
  const p = run.data.planned.find((r) => r.material === FG);
  expect(p && p.dueDate === '2031-12-15' && p.startDate === '2031-12-10', JSON.stringify(run.data.planned).slice(0, 300));
  const buy = run.data.purchases.find((r) => r.material === A);
  expect(buy && buy.needDate === '2031-12-10' && buy.orderDate === '2031-12-05', 'casing order date: ' + JSON.stringify(buy));
});
await step('master production schedule: a released schedule is independent demand in the next run', async () => {
  const m = must(await api('/api/pp/docs/MPS', 'POST', { header: { plant: '1010', title: 'Q1 build (e2e demo)' }, lines: [{ material: FG, date: '2031-12-12', qty: 6 }] }), 'mps');
  await act('MPS', m.number, 'release', {}, 'pp');
  await go('/pp/mps/' + m.number);
  await page.getByRole('heading', { name: /Master production schedule MP-/ }).waitFor();
  await go('/pp/mrp');
  await page.getByRole('button', { name: 'Run MRP' }).click();
  await page.getByRole('heading', { name: /MRP run MR-/ }).waitFor();
  await page.getByRole('status').filter({ hasText: /master production schedules were planned as independent demand/ }).waitFor();
});
await step('multi-plant: one run for two plants', async () => {
  await go('/pp/mrp');
  await page.getByLabel('Further plants').fill('1020');
  await page.getByRole('button', { name: 'Run MRP' }).click();
  await page.waitForURL(/#\/pp\/mrprun$/);
  const runs = must(await api('/api/pp/docs/MRPRUN'), 'runs').sort((x, y) => y.id - x.id).slice(0, 2).map((r) => r.data.plant).sort();
  expect(runs.join() === '1010,1020', runs.join());
});
await step('scheduling: labour pool limits the work centre; backward scheduling and the sequencing screen', async () => {
  await ref('pp', 'PP_RESOURCE', 'FIT-W5', { name: 'Fitters (e2e demo)', plant: '1010', type: 'LABOUR', hoursPerDay: 1 });
  await ref('pp', 'WC_RESOURCE', 'WC-ASSEMBLY-FIT', { workCentre: 'WC-ASSEMBLY', resource: 'FIT-W5', ratioPct: 100 });
  const mk = async (due) => must(await api('/api/pp/docs/PRODORDER', 'POST', { header: { material: FG, plant: '1010', companyCode: '1000', storageLocation: '0001', qty: 10, docDate: today, currency: 'INR', ...(due ? { dueDate: due } : {}) }, lines: [] }), 'prd').number;
  const o1 = await mk('2031-12-30'), o2 = await mk('2031-12-01');
  await go('/pp/prodorder/' + o2);
  await page.getByRole('button', { name: 'Schedule backward from the due date' }).click();
  await page.getByText('Scheduled backward from the due date.').waitFor();
  await page.getByText(/Mode BACKWARD/).waitFor();
  const d = must(await api(`/api/pp/docs/PRODORDER/${o2}`), 'o2');
  expect(d.data.scheduledFinish === '2031-12-01' && d.data.scheduleMode === 'BACKWARD', JSON.stringify(d.data).slice(0, 300));
  await go('/pp/sequencing');
  const cmp = await text(page.getByRole('table', { name: 'Rule comparison' }));
  expect(cmp.includes('Earliest due date') && cmp.includes('(best)'), cmp);
  await page.getByRole('button', { name: 'Store this sequence on the orders' }).click();
  await page.getByText('Sequence stored on the orders.').waitFor();
  const s1 = must(await api(`/api/pp/docs/PRODORDER/${o1}`), 'o1');
  expect(s1.data.sequenceRule === 'EDD' && s1.data.sequenceNo >= 1, JSON.stringify(s1.data).slice(0, 200));
  await go('/pp/capacity');
  await page.getByRole('table', { name: 'Resource FIT-W5' }).waitFor();
});
await step('PLM: change request to change; effectivity by serial; frozen baseline blocks a release until an approved change; compare; variant configuration', async () => {
  const mat = async (d) => must(await api('/api/masterdata/materials', 'POST', { description: d + ' (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), d).number;
  const P = await mat('Valve body'), C1 = await mat('Stem'), C2 = await mat('Gasket'), C3 = await mat('Heavy stem');
  const mk = async (version, from, comps) => must(await api('/api/plm/docs/BOM', 'POST', { header: { material: P, plant: '1010', version, validFrom: from, baseQty: 1, uom: 'EA' }, lines: comps.map(([c, q]) => ({ component: c, qty: q, uom: 'EA' })) }), 'bom ' + version);
  const v1 = await mk('1', '2026-01-01', [[C1, 2], [C2, 1]]);
  await act('BOM', v1.number, 'release');
  // request -> change
  const cr = must(await api('/api/plm/docs/CHANGEREQ', 'POST', { header: { title: 'Stem bends (e2e demo)', material: P, plant: '1010', reason: 'Field failures', priority: 'HIGH' }, lines: [] }), 'cr');
  await act('CHANGEREQ', cr.number, 'submit'); await act('CHANGEREQ', cr.number, 'accept');
  await go('/plm/changereq/' + cr.number);
  await page.getByRole('button', { name: 'Convert', exact: true }).click();
  await page.getByRole('heading', { name: /Engineering change EC-/ }).waitFor();
  const crNow = must(await api('/api/plm/docs/CHANGEREQ/' + cr.number), 'cr2');
  expect(crNow.status === 'CONVERTED' && crNow.data.change, JSON.stringify(crNow));
  // a change with serial effectivity, approved and implemented
  const v2 = await mk('2', '2026-07-01', [[C1, 3], [C2, 1]]);
  const ch = must(await api('/api/plm/docs/CHANGE', 'POST', { header: { title: 'Stronger stem (e2e demo)', material: P, plant: '1010', reason: 'Fix', targetBom: v2.number, effectivityType: 'SERIAL', effectiveFrom: '1000' }, lines: [] }), 'ch');
  await act('CHANGE', ch.number, 'submit');
  const imp = must(await api(`/api/plm/changes/${ch.number}/impact`), 'impact');
  expect(imp.sections.some((s) => s.title === 'Open purchase requisitions'), 'impact lists requisitions');
  await act('CHANGE', ch.number, 'approve');
  const cur = must(await api('/api/plm/docs/CHANGE/' + ch.number), 'ch2');
  expect(cur.status === 'APPROVED', 'no approval chain is configured, so approve completes: ' + cur.status);
  must(await api(`/api/plm/changes/${ch.number}/implement`, 'POST', {}), 'implement');
  await go('/plm/effectivity');
  await setField('Product', P);
  await page.getByLabel('Serial number').fill('1500');
  await page.getByRole('button', { name: 'Look up' }).click();
  await page.getByRole('status').filter({ hasText: /version 2/ }).waitFor();
  await page.getByLabel('Serial number').fill('999');
  await page.getByRole('button', { name: 'Look up' }).click();
  await page.getByRole('status').filter({ hasText: /version 1/ }).waitFor();
  // baseline
  const bl = must(await api('/api/plm/docs/BASELINE', 'POST', { header: { title: 'Freeze (e2e demo)', material: P, plant: '1010' }, lines: [] }), 'bl');
  await go('/plm/baseline/' + bl.number);
  await page.getByRole('table', { name: 'Frozen components' }).waitFor();
  await page.getByLabel('Compare with').fill('CURRENT');
  await page.getByRole('button', { name: 'Compare', exact: true }).click();
  await page.getByRole('status').filter({ hasText: /Identical to CURRENT/ }).waitFor();
  const v3 = await mk('3', '2026-11-20', [[C1, 3], [C3, 1]]);
  const blocked = await api(`/api/plm/docs/BOM/${v3.number}/actions/release`, 'POST', { params: {} });
  expect(blocked.status === 422 && JSON.stringify(blocked.body).includes('frozen by baseline'), 'frozen product: ' + blocked.status + JSON.stringify(blocked.body).slice(0, 200));
  // variant family
  const fam = must(await api('/api/plm/docs/VARFAMILY', 'POST', { header: { title: 'Valve family (e2e demo)', baseMaterial: P, plant: '1010' }, lines: [
    { characteristic: 'Trim', value: 'Standard', action: 'NONE' }, { characteristic: 'Trim', value: 'Heavy', action: 'REPLACE', replaces: C1, component: C3 }] }), 'fam');
  await act('VARFAMILY', fam.number, 'activate');
  const VM = await mat('Valve heavy trim');
  await go('/plm/varfamily/' + fam.number);
  await page.getByLabel('Trim').selectOption('Heavy');
  await page.getByRole('button', { name: 'Resolve the bill of material' }).click();
  const t = await text(page.getByRole('table', { name: 'Resolved components' }));
  expect(t.includes(C3) && !t.includes(C1), t);
  await page.getByLabel('Variant material').fill(VM);
  await page.getByRole('button', { name: 'Create the draft BOM' }).click();
  await page.getByText('Draft BOM created.').waitFor();
  await page.getByRole('table', { name: 'Variants' }).waitFor();
});
const addDays = (d, n) => { const x = new Date(d + 'T00:00:00Z'); x.setUTCDate(x.getUTCDate() + n); return x.toISOString().slice(0, 10); };
let PRESS, PUMP5;
await step('PM: functional locations, strategy packages, usage forecast, schedule preview, horizon run and equipment from a template', async () => {
  const mk = async (kind, header, lines = []) => must(await api(`/api/pm/docs/${kind}`, 'POST', { header, lines }), kind);
  const site = await mk('FUNCLOC', { name: 'Works (e2e demo)', category: 'SITE', plant: '1010' });
  const hall = await mk('FUNCLOC', { name: 'Hall 2 (e2e demo)', category: 'BUILDING', plant: '1010', parent: site.number });
  const line = await mk('FUNCLOC', { name: 'Line 3 (e2e demo)', category: 'PRODUCTION_LINE', plant: '1010', parent: hall.number });
  const base = { companyCode: '1000', plant: '1010', costCentre: 'CC1000' };
  PRESS = (await mk('EQUIPMENT', { ...base, name: 'Press (e2e demo)', meterUnit: 'hours', functionalLocation: line.number })).number;
  PUMP5 = (await mk('EQUIPMENT', { ...base, name: 'Pump (e2e demo)', meterUnit: 'hours' })).number;
  await act('EQUIPMENT', PRESS, 'record_meter', { reading: 100, date: addDays(today, -10) }, 'pm');
  await act('EQUIPMENT', PRESS, 'record_meter', { reading: 300, date: today }, 'pm');
  await mk('MAINTPLAN', { equipment: PRESS, description: 'Overhaul every 500 hours (e2e demo)', kind: 'METER', intervalMeter: 500, lastDoneMeter: 0 });
  const st = await mk('MAINTSTRATEGY', { title: 'Pump care (e2e demo)', basis: 'DAYS' }, [
    { code: '1M', name: 'Monthly check', cycle: 30, checklist: 'Check oil; Check leaks' },
    { code: '2M', name: 'Bimonthly bearing change', cycle: 60, checklist: 'Replace bearing' }]);
  await act('MAINTSTRATEGY', st.number, 'activate', {}, 'pm');
  await mk('MAINTPLAN', { equipment: PUMP5, description: 'Pump care (e2e demo)', kind: 'CALENDAR', strategy: st.number, lastDoneDate: addDays(today, -30) });
  await go('/pm/locations');
  const tree = await text(page.getByRole('list', { name: 'Location tree' }));
  expect(tree.includes(line.number) && tree.includes(PRESS) && tree.includes('Hall 2 (e2e demo)'), tree);
  await go('/pm/schedule');
  const tbl = await text(page.getByRole('table', { name: 'Coming calls' }));
  expect(tbl.includes('Usage forecast') && tbl.includes('Monthly check'), tbl);
  expect(tbl.includes(addDays(today, 10)), 'the meter plan is forecast ten days out: ' + tbl);
  await go('/pm/due');
  await page.getByLabel('Horizon days').fill('15');
  await page.getByRole('button', { name: 'Generate orders' }).click();
  await page.getByText(/Created 2 order\(s\)/).waitFor();
  const orders = must(await api('/api/pm/docs/MAINTORDER'), 'orders');
  const pk = orders.find((o) => o.data.maintPackage === 'Monthly check');
  expect(pk && pk.data.checklistItems.length === 2, JSON.stringify(orders.map((o) => o.data.maintPackage)));
  const fc = orders.find((o) => o.data.equipment === PRESS);
  expect(fc && fc.data.plannedDate === addDays(today, 10), 'planned for the forecast date: ' + (fc && fc.data.plannedDate));
  await ref('pm', 'EQUIP_TEMPLATE', 'TPL-W5-TRUCK', { name: 'Delivery truck (e2e demo)', templateType: 'FLEET', category: 'VEHICLE', meterUnit: 'km', defaultTask: 'Service every 10000 km', defaultKind: 'METER', defaultIntervalMeter: 10000 });
  await go('/pm/fromtemplate');
  await page.locator('select[aria-label="Template"]').selectOption('TPL-W5-TRUCK');
  await page.getByLabel('Equipment name').fill('Truck MH-12 (e2e demo)');
  await page.getByLabel('Equipment cost centre').fill('CC1000');
  await page.getByRole('button', { name: 'Create equipment' }).click();
  await page.getByText(/Created equipment/).waitFor();
  const eqs = must(await api('/api/pm/docs/EQUIPMENT'), 'eqs');
  const tr = eqs.find((e) => e.data.name === 'Truck MH-12 (e2e demo)');
  expect(tr && tr.data.category === 'VEHICLE' && tr.data.meterUnit === 'km', JSON.stringify(tr && tr.data));
  const plans = must(await api('/api/pm/docs/MAINTPLAN'), 'plans');
  expect(plans.some((x) => x.data.equipment === tr.number && x.data.nextDueMeterMilli === 10000000), 'first plan from the template');
});
await step('PM: old sensor readings are rolled up into daily aggregates from the predictive page', async () => {
  const pr = must(await api('/api/pm/docs/SENSORPROFILE', 'POST', { header: { equipment: PUMP5, measure: 'VIBRATION', unit: 'mm/s', warnAbove: 4, alarmAbove: 7 }, lines: [] }), 'profile');
  const old = new Date(Date.now() - 60 * 86400000).toISOString().slice(0, 11);
  const res = must(await api('/api/pm/sensors/readings', 'POST', { readings: [{ equipment: PUMP5, measure: 'VIBRATION', value: '1', at: old + '08:00:00Z' }, { equipment: PUMP5, measure: 'VIBRATION', value: '3', at: old + '12:00:00Z' }] }), 'ingest');
  expect(res.accepted === 2, JSON.stringify(res));
  await go('/pm/predictive');
  await page.getByRole('button', { name: 'Roll up old readings' }).click();
  await page.getByText(/Wrote 1 daily aggregate/).waitFor();
  const aggs = must(await api('/api/pm/docs/SENSORAGG'), 'aggs');
  expect(aggs.length === 1 && aggs[0].data.count === 2, JSON.stringify(aggs.map((a) => a.data)));
  const hist = must(await api(`/api/pm/sensors/history?equipment=${PUMP5}&measure=VIBRATION`), 'history');
  expect(hist.length === 1 && hist[0].source === 'AGGREGATE' && hist[0].max === 3000, JSON.stringify(hist));
});
await step('PP: confirmation records scrap and yield (shown on the order); a vision checkpoint that holds an operation blocks the confirmation until a result passes', async () => {
  const mk = async () => must(await api('/api/pp/docs/PRODORDER', 'POST', { header: { material: FG, plant: '1010', companyCode: '1000', storageLocation: '0001', qty: 10, docDate: today, currency: 'INR' }, lines: [] }), 'prd').number;
  const o1 = await mk();
  await act('PRODORDER', o1, 'release', {}, 'pp');
  await act('PRODORDER', o1, 'confirm', { operation: 10, minutes: 30, qty: 10, scrap: 1, scrapReason: 'Burr (e2e demo)' }, 'pp');
  await go('/pp/prodorder/' + o1);
  const yt = await text(page.getByRole('table', { name: 'Yield by operation' }));
  expect(yt.includes('Yield %') && yt.includes('90.0'), yt);
  await page.getByText(/Rolled throughput yield 90.0 %/).waitFor();
  must(await api('/api/config/reference/qm/VISION_CHECKPOINT', 'POST', { code: 'VC-W5-GATE', active: true, fields: { name: 'Assembly camera (e2e demo)', productionLine: 'WC-ASSEMBLY', processStep: '10', holdsOperation: true, minConfidenceBp: 8000 } }), 'checkpoint');
  const o2 = await mk();
  await act('PRODORDER', o2, 'release', {}, 'pp');
  const refused = await api(`/api/pp/docs/PRODORDER/${o2}/actions/confirm`, 'POST', { params: { operation: 10, minutes: 10 } });
  expect(refused.status === 422 && JSON.stringify(refused.body).includes('VC-W5-GATE'), JSON.stringify(refused));
  const nope = await api('/api/qm/docs/VISIONRESULT', 'POST', { header: { checkpoint: 'VC-W5-GATE', imageRef: 'img/1.png', productionOrder: o2, operation: '99' }, lines: [] });
  expect(nope.status === 422 && JSON.stringify(nope.body).includes('no operation 99'), JSON.stringify(nope));
  const bad = must(await api('/api/qm/docs/VISIONRESULT', 'POST', { header: { checkpoint: 'VC-W5-GATE', imageRef: 'img/2.png?defect=crack@9300', productionOrder: o2, operation: '10' }, lines: [] }), 'bad result');
  expect(bad.data.finalVerdict === 'FAIL', JSON.stringify(bad.data).slice(0, 200));
  const still = await api(`/api/pp/docs/PRODORDER/${o2}/actions/confirm`, 'POST', { params: { operation: 10, minutes: 10 } });
  expect(still.status === 422, 'a failed result still holds: ' + still.status);
  must(await api('/api/qm/docs/VISIONRESULT', 'POST', { header: { checkpoint: 'VC-W5-GATE', imageRef: 'img/3.png', productionOrder: o2, operation: '10' }, lines: [] }), 'passing result');
  await act('PRODORDER', o2, 'confirm', { operation: 10, minutes: 10 }, 'pp');
});
//@@NEXT@@
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
