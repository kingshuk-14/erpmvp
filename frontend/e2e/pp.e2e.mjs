// Browser end-to-end of PLM depth: document vault and control (revisions, STEP ingestion, markups, e-signature release), EBOM to MBOM gates, standard parts, requirements traceability, as-built and product record. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node plm.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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



let FG, A, PRD, RW;
await login('admin', ADMIN_PW);
await step('setup: product with a released BOM, routing and a released work instruction', async () => {
  const mat = async (d) => must(await api('/api/masterdata/materials', 'POST', { description: d + ' (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), d).number;
  FG = await mat('Valve'); A = await mat('Body');
  const bom = must(await api('/api/plm/docs/BOM', 'POST', { header: { material: FG, plant: '1010', version: '1', validFrom: '2026-01-01', baseQty: 1, uom: 'EA' }, lines: [{ component: A, qty: 1, uom: 'EA' }] }), 'bom');
  await act('BOM', bom.number, 'release');
  const rt = must(await api('/api/plm/docs/ROUTING', 'POST', { header: { material: FG, plant: '1010', version: '1', validFrom: '2026-01-01' }, lines: [{ operation: 10, workCentre: 'WC-ASSEMBLY', description: 'Assemble', setupMinutes: 30, runMinutes: 2 }] }), 'rt');
  await act('ROUTING', rt.number, 'release');
  const wi = must(await api('/api/pp/docs/WORKINSTR', 'POST', { header: { material: FG, plant: '1010', title: 'Assemble the valve (e2e demo)' }, lines: [
    { operation: 10, step: 1, text: 'Fit the seal', type: 'CHECK', required: true }, { operation: 10, step: 2, text: 'Torque (Nm)', type: 'MEASURE', required: true, min: 9, max: 11 }] }), 'wi');
  await act('WORKINSTR', wi.number, 'release', {}, 'pp');
  PRD = must(await api('/api/pp/docs/PRODORDER', 'POST', { header: { material: FG, plant: '1010', companyCode: '1000', storageLocation: '0001', qty: 10, docDate: today, currency: 'INR', dueDate: '2020-01-01' }, lines: [] }), 'prd').number;
  await act('PRODORDER', PRD, 'release', {}, 'pp');
  must(await api(`/api/pp/orders/${PRD}/schedule`, 'POST', {}), 'schedule');
});
await step('shop floor: tablet viewport, confirmation is refused until the required steps are recorded, then works', async () => {
  await page.setViewportSize({ width: 820, height: 1100 });
  await go('/pp/shopfloor');
  await page.getByRole('listitem').filter({ hasText: PRD }).click();
  await page.getByLabel('Minutes worked').fill('20'); await page.getByLabel('Pieces produced').fill('10');
  await page.getByRole('button', { name: 'Confirm', exact: true }).click();
  await page.getByText(/required work-instruction step/).waitFor();
  await page.getByRole('button', { name: 'Done 10.1' }).click();
  await page.getByTestId('step-10.1').getByText('Done').waitFor();
  await page.getByLabel('Value 10.2').fill('12'); await page.getByRole('button', { name: 'Record 10.2' }).click();
  await page.getByTestId('step-10.2').getByText('Out of limits').waitFor();
  await page.getByLabel('Value 10.2').fill('10.5'); await page.getByRole('button', { name: 'Record 10.2' }).click();
  await page.getByTestId('step-10.2').getByText('Done 10.5').waitFor();
  await page.getByRole('button', { name: 'Confirm', exact: true }).click();
  await page.getByText('Operation confirmed.').waitFor();
});
await step('defect: rework creates a scheduled rework order; scrap opens a replacement planned order', async () => {
  await page.setViewportSize({ width: 1360, height: 1000 });
  await go('/pp/prodorder/' + PRD);
  await page.getByLabel('Defective quantity').fill('3'); await page.getByLabel('Defect reason').fill('Leak at the seal (e2e demo)');
  await page.getByRole('button', { name: 'Report defect' }).click();
  await page.getByText('Rework order created and scheduled.').waitFor();
  const t = await text(page.getByRole('table', { name: 'Defects' }));
  RW = t.match(/PRD-\d+/)[0];
  expect(RW !== PRD, t);
  const r = must(await api(`/api/pp/docs/PRODORDER/${RW}`), 'rw');
  expect(r.status === 'RELEASED' && r.data.parentOrder === PRD && r.data.scheduledFinish, JSON.stringify(r.data).slice(0, 200));
  await page.getByLabel('Defective quantity').fill('1'); await page.getByLabel('Disposition').selectOption('SCRAP'); await page.getByLabel('Defect reason').fill('Cracked (e2e demo)');
  await page.getByRole('button', { name: 'Report defect' }).click();
  await page.getByText('Scrap recorded; replacement planned.').waitFor();
  await page.getByRole('table', { name: 'Defects' }).getByText(/PL-/).waitFor();
  const bad = await api(`/api/pp/docs/PRODORDER/${PRD}/actions/complete`, 'POST', { params: {} });
  expect(bad.status === 409, 'complete blocked while rework is open: ' + bad.status);
});
await step('alerts: the late order and open rework are listed; acknowledge works', async () => {
  await go('/pp/alerts');
  await page.getByRole('table', { name: 'Open alerts' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Open alerts' }));
  expect(t.includes('LATE') && t.includes('CRITICAL') && t.includes('REWORK_OPEN'), t);
  expect(t.includes('Told'), 'the Told column lists who was notified: ' + t);
  await page.getByRole('button', { name: /^Acknowledge AL-/ }).first().click();
  await page.getByText(/acknowledged\./).waitFor();
});
await step('OEE: downtime recorded in the browser lowers availability; the work centre is the bottleneck', async () => {
  await go('/pp/downtime/new');
  await page.getByLabel('Work centre').fill('WC-ASSEMBLY'); await page.getByLabel('Date', { exact: true }).fill(today); await page.getByLabel('Minutes down').fill('60');
  await page.getByLabel('Reason').selectOption('BREAKDOWN');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Downtime DT-/ }).waitFor();
  await go('/pp/oee');
  const t = await text(page.getByRole('table', { name: 'OEE by work centre' }));
  expect(t.includes('WC-ASSEMBLY') && t.includes('Bottleneck'), t);
  const p = await text(page.getByRole('table', { name: 'Downtime Pareto' }));
  expect(p.includes('BREAKDOWN'), p);
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
