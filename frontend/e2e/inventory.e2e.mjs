// Browser end-to-end of inventory depth in Materials: FIFO, batches, serial numbers, reservations, reorder proposals, ageing and expiry (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node inventory.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const newMaterial = async (d) => must(await api('/api/masterdata/materials', 'POST', { description: d, materialType: 'RAW', baseUom: 'EA' }), 'material').number;
const setup = (m, extra) => api('/api/mm/docs/MATPLANT', 'POST', { header: { material: m, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'RM', ...extra }, lines: [] });
const initial = async (m, qty, price, extra = {}) => {
  const d = must(await api('/api/mm/docs/MOVE', 'POST', { header: { movementType: 'INITIAL_STOCK', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: new Date().toISOString().slice(0, 10), currency: 'INR' }, lines: [{ material: m, qty, unitPrice: price, ...extra }] }), 'initial stock');
  return must(await api(`/api/mm/docs/MOVE/${d.number}/actions/post`, 'POST', { params: {} }), 'post');
};
const tomorrowPlus = (n) => new Date(Date.now() + n * 86400000).toISOString().slice(0, 10);

let BM, SM, RM;
await login('admin', ADMIN_PW);

await step('setup: FIFO and batch managed, serial managed and reorder materials with initial stock (demo data)', async () => {
  BM = await newMaterial('Batch FIFO item (e2e demo)'); SM = await newMaterial('Serial item (e2e demo)'); RM = await newMaterial('Reorder item (e2e demo)');
  must(await setup(BM, { priceControl: 'FIFO', tracking: 'BATCH' }), 'setup BM');
  must(await setup(SM, { tracking: 'SERIAL' }), 'setup SM');
  must(await setup(RM, { reorderPoint: 100, reorderQty: 250 }), 'setup RM');
  await initial(BM, 10, 5000, { batch: 'B-NEAR', expiryDate: tomorrowPlus(5) });
  await initial(BM, 10, 6000, { batch: 'B-FAR', expiryDate: tomorrowPlus(400) });
  await initial(SM, 2, 90000, { serials: 'SN-1,SN-2' });
  await initial(RM, 40, 1000);
});

await step('stock overview shows traceability, reserved and available quantity', async () => {
  await go('/mm/stock');
  const t = page.getByRole('table', { name: 'Stock' });
  await t.waitFor();
  const body = await text(t);
  expect(body.includes('FIFO') && body.includes('BATCH') && body.includes('SERIAL'), body);
  await page.getByRole('link', { name: 'Reorder' }).waitFor();
});

await step('batches page lists batches with expiry and serial numbers with status', async () => {
  await go('/mm/tracking');
  const b = await text(page.getByRole('table', { name: 'Batches' }));
  expect(b.includes('B-NEAR') && b.includes('B-FAR'), b);
  const s = await text(page.getByRole('table', { name: 'Serial numbers' }));
  expect(s.includes('SN-1') && s.includes('SN-2') && s.includes('IN_STOCK'), s);
  await page.screenshot({ path: `${SHOTS}/20-tracking.png` });
});

await step('an issue without a batch takes the batch that expires first and the trace shows it', async () => {
  const d = must(await api('/api/mm/docs/MOVE', 'POST', { header: { movementType: 'ISSUE_COST_OBJECT', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: new Date().toISOString().slice(0, 10), currency: 'INR', costObject: 'CC1000' }, lines: [{ material: BM, qty: 4 }] }), 'issue');
  must(await api(`/api/mm/docs/MOVE/${d.number}/actions/post`, 'POST', { params: {} }), 'post issue');
  await go('/mm/tracking');
  await page.getByLabel('Material filter').fill(BM);
  await page.getByLabel('Batch', { exact: true }).fill('B-NEAR');
  await page.getByRole('button', { name: 'Trace' }).click();
  const r = page.getByRole('table', { name: 'Trace movements' });
  await r.waitFor();
  const t = await text(r);
  expect(t.includes('INITIAL_STOCK') && t.includes('GI_COST_OBJECT'), t);
  const b = await text(page.getByRole('table', { name: 'Batches' }));
  expect(/B-NEAR[^B]*6/.test(b), b);
});

await step('a reservation earmarks stock: the overview shows it and an issue without the reservation is refused', async () => {
  const r = must(await api('/api/mm/docs/RESV', 'POST', { header: { companyCode: '1000', plant: '1010', costObjectType: 'COST_CENTER', costObject: 'CC1000', requiredDate: tomorrowPlus(7) }, lines: [{ material: SM, qty: 1 }, { material: BM, qty: 14 }] }), 'reservation');
  await go('/mm/stock');
  const t = page.getByRole('table', { name: 'Stock' });
  await t.waitFor();
  const row = await text(t.locator('tr', { hasText: BM }).first());
  expect(row.includes('14'), row);
  const d = must(await api('/api/mm/docs/MOVE', 'POST', { header: { movementType: 'ISSUE_COST_OBJECT', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: tomorrowPlus(0), currency: 'INR', costObject: 'CC9999' }, lines: [{ material: BM, qty: 3 }] }), 'issue draft');
  const p = await api(`/api/mm/docs/MOVE/${d.number}/actions/post`, 'POST', { params: {} });
  expect(p.status === 422 && JSON.stringify(p.body).includes('reserved'), JSON.stringify(p.body));
  await go(`/mm/resv/${r.number}`);
  await page.getByRole('heading', { name: /Material reservation RSV-/ }).waitFor();
  expect((await text(page.locator('.page-header .badge').first())).includes('OPEN'));
});

await step('a reservation for a project that does not exist is refused by the project module', async () => {
  const r = await api('/api/mm/docs/RESV', 'POST', { header: { companyCode: '1000', plant: '1010', costObjectType: 'PROJECT', costObject: 'PJ-0000999', requiredDate: tomorrowPlus(3) }, lines: [{ material: RM, qty: 1 }] });
  expect(r.status === 422 && /does not exist/.test(JSON.stringify(r.body)), JSON.stringify(r.body));
});

await step('reorder: the material below its point is proposed and draft requisitions are created', async () => {
  await go('/mm/reorder');
  const t = page.getByRole('table', { name: 'Reorder proposals' });
  await t.waitFor();
  const rows = await text(t);
  expect(rows.includes(RM) && rows.includes('250'), rows);
  await page.getByRole('button', { name: 'Create draft requisitions' }).click();
  await page.getByRole('heading', { name: /Purchase requisition PRQ-/ }).waitFor();
  await go('/mm/reorder');
  await page.getByText('Nothing is at or below its reorder point.').waitFor();
});

await step('ageing and expiry: buckets render and the near batch is flagged as expiring', async () => {
  await go('/mm/ageing');
  const b = await text(page.getByRole('table', { name: 'Ageing buckets' }));
  expect(b.includes('0-90 days') && b.includes('Total'), b);
  const e = await text(page.getByRole('table', { name: 'Expiring batches' }));
  expect(e.includes('B-NEAR') && e.includes('EXPIRING') && !e.includes('B-FAR'), e);
  await page.screenshot({ path: `${SHOTS}/21-ageing.png` });
});

await step('warehouse: a quantity that fits no single bin gets a putaway plan split over the bins', async () => {
  for (const [code, type, cap, seq] of [['E9R', 'REC'], ['E9I', 'ISS'], ['E9A', 'STO', 30, 2], ['E9B', 'STO', 30, 1]]) {
    must(await api('/api/wm/docs/BIN', 'POST', { header: { plant: '1010', storageLocation: '0009', binCode: code, storageType: type, ...(cap ? { capacity: cap, sequence: seq } : {}) }, lines: [] }), 'bin ' + code);
  }
  await go('/wm/putaway');
  await page.getByLabel('Plant').fill('1010'); await page.getByLabel('Storage location').fill('0009'); await page.getByLabel('Material').fill(BM); await page.getByLabel('Quantity').fill('50');
  await page.getByRole('button', { name: 'Suggest' }).click();
  const t = page.getByRole('table', { name: 'Putaway plan' });
  await t.waitFor();
  const rows = await text(t);
  expect(rows.includes('E9A') && rows.includes('E9B') && rows.includes('split'), rows);
});

await step('sales: the availability check promises from free stock and says SHORT beyond it', async () => {
  await go('/sd/atp');
  await page.getByLabel('Material').fill(BM); await page.getByLabel('Plant').fill('1010'); await page.getByLabel('Quantity').fill('2');
  await page.getByRole('button', { name: 'Check' }).click();
  await page.getByLabel('Availability result').waitFor();
  expect((await text(page.getByLabel('Availability result'))).includes('AVAILABLE'));
  await page.getByLabel('Quantity').fill('5000');
  await page.getByRole('button', { name: 'Check' }).click();
  await page.getByText('No date can be promised.').waitFor();
});

await step('a user without material permissions is not let into the pages', async () => {
  await logout();
  await login('employee', DEMO_PW);
  await go('/mm/reorder');
  await page.getByText('Not permitted').waitFor();
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\ninventory e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
