// Browser end-to-end of maintenance depth: calibration schedule shared with quality, statutory inspection compliance, reliability, and the mobile PWA screens with the offline queue (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node maintenance.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const context = await browser.newContext({ viewport: { width: 1360, height: 1000 } });
const page = await context.newPage();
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


let INST, VESSEL, PUMP, ORD, CAL;
const maint = (kind, n, a, params = {}) => act(kind, n, a, params, 'pm');

await login('admin', ADMIN_PW);

await step('setup: cost centre assignment, a gauge flagged for calibration, a pressure vessel, a pump with a service order carrying a 3-step checklist', async () => {
  must(await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code: 'CC1000', active: true, fields: { name: 'Maintenance (e2e demo)', activityRatePerHour: 60000, profitCentre: 'PC-1' } }), 'cc');
  const base = { companyCode: '1000', plant: '1010', costCentre: 'CC1000' };
  INST = must(await api('/api/pm/docs/EQUIPMENT', 'POST', { header: { ...base, name: 'Gauge block set (e2e demo)', category: 'gauge', calibrationRequired: true, calibrationIntervalDays: 30 }, lines: [] }), 'inst').number;
  VESSEL = must(await api('/api/pm/docs/EQUIPMENT', 'POST', { header: { ...base, name: 'Air receiver (e2e demo)', category: 'pressure vessel', jurisdiction: 'XX-1' }, lines: [] }), 'vessel').number;
  PUMP = must(await api('/api/pm/docs/EQUIPMENT', 'POST', { header: { ...base, name: 'Cooling pump (e2e demo)', category: 'pump', twinId: 'TWIN-DEMO' }, lines: [] }), 'pump').number;
  ORD = must(await api('/api/pm/docs/MAINTORDER', 'POST', { header: { companyCode: '1000', plant: '1010', equipment: PUMP, type: 'PREVENTIVE', description: 'Quarterly service (e2e demo)', plannedDate: today, checklist: 'Isolate power\nReplace bearing\nTest run' }, lines: [] }), 'order').number;
  await maint('MAINTORDER', ORD, 'release');
});

await step('calibration: the instrument is not calibrated; a calibration record makes it valid and both modules show the same schedule', async () => {
  await go('/pm/calibration');
  let t = await text(page.getByRole('table', { name: 'Calibration schedule' }));
  expect(t.includes(INST) && t.includes('NOT_CALIBRATED'), 'before: ' + t);
  CAL = must(await api('/api/qm/docs/CALREC', 'POST', { header: { equipment: INST, performedOn: today, performedBy: 'Lab (e2e demo)', referenceStandard: 'Standard (e2e demo)' }, lines: [{ characteristic: '10 mm block', nominal: 10, tolerance: 0.01, asFound: 10.002 }] }), 'calrec');
  expect(CAL.data.result === 'IN_TOLERANCE', 'result ' + CAL.data.result);
  await go('/qm/calibration');
  await page.getByRole('heading', { name: 'Calibration schedule' }).waitFor();
  t = await text(page.getByRole('table', { name: 'Calibration schedule' }));
  expect(t.includes(INST) && t.includes('VALID') && t.includes('IN_TOLERANCE'), 'qm after: ' + t);
  await go('/pm/equipment/' + INST);
  await page.getByText(/Calibration state VALID/).waitFor();
});

await step('calibration: a gauge found out of tolerance and failing locks the instrument out and a calibration order can be generated', async () => {
  const c = must(await api('/api/qm/docs/CALREC', 'POST', { header: { equipment: INST, performedOn: today, performedBy: 'Lab (e2e demo)', referenceStandard: 'Standard (e2e demo)' }, lines: [{ characteristic: '10 mm block', nominal: 10, tolerance: 0.01, asFound: 10.05, asLeft: 10.04 }] }), 'calrec2');
  expect(c.data.result === 'FAILED', 'result ' + c.data.result);
  await go('/pm/calibration');
  await page.getByRole('table', { name: 'Calibration schedule' }).getByText('LOCKED_OUT').waitFor();
  await page.getByRole('button', { name: 'Generate calibration orders' }).click();
  await page.getByRole('status').filter({ hasText: /Created 1 calibration order/ }).waitFor();
  await page.getByRole('button', { name: 'Generate calibration orders' }).click();
  await page.getByRole('status').filter({ hasText: /Nothing needs a calibration order/ }).waitFor();
});

await step('statutory inspections: the demo requirement applies to the vessel; recording a passed inspection makes it compliant', async () => {
  await go('/pm/compliance');
  let t = await text(page.getByRole('table', { name: 'Compliance' }));
  expect(t.includes(VESSEL) && t.includes('NEVER_INSPECTED'), 'before: ' + t);
  expect(!t.includes(PUMP), 'the pump is not pressure equipment');
  await page.getByRole('status').filter({ hasText: /1 mandatory requirement\(s\) not met/ }).waitFor();
  must(await api('/api/pm/docs/STATINSPECTION', 'POST', { header: { equipment: VESSEL, requirement: 'DEMO-PRESSURE', inspectedOn: today, inspector: 'Inspector (e2e demo)', outcome: 'PASSED' }, lines: [] }), 'statinspection');
  await go('/pm/due'); await go('/pm/compliance');
  await page.getByRole('status').filter({ hasText: /0 mandatory requirement\(s\) not met/ }).waitFor();
  t = await text(page.getByRole('table', { name: 'Compliance' }));
  expect(t.includes('COMPLIANT'), 'after: ' + t);
  await go('/pm/statinspection');
  await page.getByRole('heading', { name: /Inspection records|Statutory/ }).first().waitFor();
});

await step('reliability: the dashboard shows fleet and per-equipment figures from breakdowns', async () => {
  const n = must(await api('/api/pm/docs/NOTIFICATION', 'POST', { header: { equipment: PUMP, type: 'BREAKDOWN', description: 'Seized (e2e demo)', priority: 'HIGH' }, lines: [] }), 'notification');
  await go('/pm/reliability');
  await page.getByRole('heading', { name: 'Reliability' }).first().waitFor();
  const t = await text(page.getByRole('table', { name: 'Reliability' }));
  expect(t.includes(PUMP), 'pump row: ' + t);
  await page.getByRole('status').filter({ hasText: /failure\(s\), MTBF/ }).waitFor();
  expect(n.number, 'notification');
});

await step('mobile: the released order is listed and opens with its checklist (installable app files are served)', async () => {
  for (const f of ['/manifest.webmanifest', '/sw.js', '/icon.svg']) { const r = await page.request.get(BASE + f); expect(r.status() === 200, f + ' ' + r.status()); }
  await go('/m');
  await page.getByRole('heading', { name: 'My maintenance orders' }).waitFor();
  await page.getByRole('link', { name: ORD }).click();
  await page.getByRole('heading', { name: new RegExp('Order ' + ORD) }).waitFor();
  expect(await page.getByRole('checkbox').count() === 3, 'three checklist steps');
  await page.getByRole('status', { name: 'Sync status' }).getByText('Online').waitFor();
});

await step('mobile: online, a step is ticked and completion is refused while steps are open', async () => {
  await page.getByLabel('Step 1: Isolate power').click();
  await page.waitForFunction(() => document.querySelector('[aria-label="Step 1: Isolate power"]').checked);
  let o = must(await api(`/api/pm/docs/MAINTORDER/${ORD}`), 'order');
  expect(o.data.checklistItems[0].done === true, 'server has step 1');
  await page.getByLabel('Findings').fill('All done (e2e demo)');
  await page.getByRole('button', { name: 'Complete order' }).click();
  await page.getByRole('alert').filter({ hasText: /checklist|step/i }).waitFor();
});

await step('mobile: offline, ticks, labour and sign-off are queued on the phone and shown at once', async () => {
  await context.setOffline(true);
  await page.getByRole('status', { name: 'Sync status' }).getByText('Offline').waitFor();
  await page.getByLabel('Step 2: Replace bearing').check();
  await page.getByLabel('Step 3: Test run').check();
  await page.getByLabel('Minutes worked').fill('30');
  await page.getByRole('button', { name: 'Confirm labour' }).click();
  await page.getByLabel('Name for sign-off').fill('Technician (e2e demo)');
  await page.getByRole('button', { name: 'Sign off' }).click();
  await page.getByRole('status', { name: 'Sync status' }).getByText(/4 change\(s\) waiting/).waitFor();
  await page.getByText(/Booked so far: 30 minutes/).waitFor();
  await page.getByText(/Signed by Technician \(e2e demo\) \(waiting to be sent\)/).waitFor();
  const q = await page.evaluate(() => JSON.parse(localStorage.getItem('alphavyne.mobile.queue')));
  expect(q.length === 4 && q.every((e) => e.params.clientRef), 'queue holds 4 entries with client references');
  globalThis.QUEUE = q;
});

await step('mobile: back online, the queue is replayed once; replaying an entry again does not double-book labour', async () => {
  await context.setOffline(false);
  await page.getByRole('status', { name: 'Sync status' }).getByText(/all changes sent/).waitFor();
  let o = must(await api(`/api/pm/docs/MAINTORDER/${ORD}`), 'order');
  expect(o.data.checklistItems.every((i) => i.done === true), 'all steps ticked on the server');
  expect(o.data.labourMinutesMilli === 30000, 'labour minutes (milli) ' + o.data.labourMinutesMilli);
  expect(o.data.signOff?.name === 'Technician (e2e demo)', 'sign-off recorded');
  const labour = globalThis.QUEUE.find((e) => e.action === 'confirm_labour');
  must(await api(`/api/pm/docs/MAINTORDER/${ORD}/actions/confirm_labour`, 'POST', { params: labour.params }), 'replay');
  o = must(await api(`/api/pm/docs/MAINTORDER/${ORD}`), 'order again');
  expect(o.data.labourMinutesMilli === 30000, 'still 30 minutes after the replay: ' + o.data.labourMinutesMilli);
});

await step('mobile: the order is completed from the phone and leaves the released list', async () => {
  await page.getByLabel('Findings').fill('Bearing replaced (e2e demo)');
  await page.getByRole('button', { name: 'Complete order' }).click();
  await page.getByRole('status').filter({ hasText: /This order is COMPLETED/ }).waitFor();
  await go('/m');
  await page.getByRole('heading', { name: 'My maintenance orders' }).waitFor();
  await page.getByRole('link', { name: ORD }).waitFor({ state: 'detached' });
});

await step('predictive maintenance: sensor readings pushed through the API raise a trend alert, then an alarm; the status page shows trend and days to alarm', async () => {
  const prof = must(await api('/api/pm/docs/SENSORPROFILE', 'POST', { header: { equipment: PUMP, measure: 'VIBRATION', unit: 'mm/s', warnAbove: 4, alarmAbove: 7, trendWindow: 4, trendSlopePerDay: 0.5 }, lines: [] }), 'profile');
  const rd = (v, d, h = '00') => ({ equipment: PUMP, measure: 'VIBRATION', value: String(v), at: `2026-11-${d}T${h}:00:00Z`, source: 'gateway (e2e demo)' });
  const r1 = must(await api('/api/pm/sensors/readings', 'POST', { readings: [rd(2.0, 15), rd(2.5, 16), rd(3.0, 17), rd(3.5, 18), rd(3.5, 18), { ...rd(1, 18), value: 'x' }] }), 'ingest');
  expect(r1.accepted === 4 && r1.duplicates === 1 && r1.rejected.length === 1 && r1.notifications.length === 1, 'ingest ' + JSON.stringify(r1));
  await go('/pm/predictive');
  await page.getByRole('heading', { name: 'Predictive maintenance' }).waitFor();
  let t = await text(page.getByRole('table', { name: 'Predictive status' }));
  expect(t.includes(PUMP) && t.includes('TREND') && t.includes('0.5') && t.includes('7'), 'status ' + t);
  const r2 = must(await api('/api/pm/sensors/readings', 'POST', { readings: [rd(7.4, 19)] }), 'alarm');
  expect(r2.notifications.length === 1, 'alarm raises a notification');
  const ns = must(await api('/api/pm/docs/NOTIFICATION'), 'list').filter((n) => n.data.source === 'PREDICTIVE');
  expect(ns.length === 2 && ns.some((n) => n.data.priority === 'URGENT' && n.data.type === 'REQUEST'), 'notifications ' + JSON.stringify(ns.map((n) => [n.number, n.data.alertKey, n.data.priority])));
  await page.reload();
  await page.getByRole('table', { name: 'Predictive status' }).getByRole('cell', { name: 'ALARM', exact: true }).waitFor();
  const refused = await api('/api/pm/docs/SENSORREADING', 'POST', { header: { equipment: PUMP, measure: 'VIBRATION', value: 1, readingAt: '2026-11-19T00:00:00Z' }, lines: [] });
  expect(refused.status === 422, 'readings cannot be entered as documents: ' + refused.status);
  await page.screenshot({ path: `${SHOTS}/pm-predictive.png`, fullPage: true });
});

await step('digital-twin scoping lists the pump with its twin id; the spares page reports the requirement for the plant', async () => {
  await go('/pm/twin');
  await page.getByRole('heading', { name: 'Digital-twin scoping' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Twin scope' }));
  expect(t.includes(PUMP) && t.includes('TWIN-DEMO'), 'twin scope ' + t.slice(0, 300));
  const st = must(await api('/api/pm/twin/' + PUMP), 'twin state');
  expect(!!st, 'twin state returned');
  await go('/pm/spares');
  await page.getByRole('heading', { name: 'Spare-parts requirement' }).waitFor();
  await page.getByRole('status').filter({ hasText: 'Horizon' }).waitFor();
  const f = must(await api('/api/pm/spares/forecast?plant=1010'), 'forecast');
  expect(Array.isArray(f.rows), 'forecast rows');
  await page.screenshot({ path: `${SHOTS}/pm-spares-twin.png`, fullPage: true });
});

await step('no unexpected console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });

await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
