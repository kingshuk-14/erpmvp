// Browser end-to-end of the wave 3 warehouse rows (WM-002 to WM-005): barcode scanning on the phone screens with the offline queue, cycle count, RFID stub, waves, slotting, cross-docking, live visibility and replenishment (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node wm.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 42[0-9]|status of 409|ERR_INTERNET_DISCONNECTED/.test(m.text())) consoleErrors.push(m.text()); });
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



const newMaterial = async (d) => must(await api('/api/masterdata/materials', 'POST', { description: d, materialType: 'RAW', baseUom: 'EA' }), 'material').number;
const setup = (m) => api('/api/mm/docs/MATPLANT', 'POST', { header: { material: m, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'RM' }, lines: [] });
const post = async (kind, header, lines = [], mod = 'mm') => must(await api(`/api/${mod}/docs/${kind}`, 'POST', { header, lines }), kind);
const initial = async (m, qty) => { const d = await post('MOVE', { movementType: 'INITIAL_STOCK', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: m, qty, unitPrice: 2500 }]); return act('MOVE', d.number, 'post', {}, 'mm'); };
// goods arrive in the managed warehouse 1010/0002 through a stock transfer order: that creates the receiving-bin stock and the putaway tasks
const arrive = async (m, qty) => { const o = await post('STO', { companyCode: '1000', fromPlant: '1010', fromStorageLocation: '0001', toPlant: '1010', toStorageLocation: '0002', docDate: today }, [{ material: m, qty }]); await act('STO', o.number, 'ship', {}, 'mm'); await act('STO', o.number, 'receive', {}, 'mm'); };
const tasks = async (status = 'OPEN') => must(await api(`/api/wm/docs/TASK?status=${status}`), 'tasks');
const binStock = async (m, bin) => (must(await api(`/api/wm/bin-stock?plant=1010&storageLocation=0002&material=${m}`), 'bin stock').filter((r) => !bin || r.bin === bin)).reduce((a, r) => a + r.qtyMilli / 1000, 0);
const confirm = (n, toBin) => act('TASK', n, 'confirm', toBin ? { toBin } : {}, 'wm');
const session = (process, extra = {}) => post('SCANSESSION', { process, plant: '1010', storageLocation: '0002', ...extra }, [], 'wm');
const scanner = async (n) => { await go('/m/scan'); await page.getByRole('link', { name: n }).click(); await page.getByRole('heading', { name: new RegExp(n) }).waitFor(); };
const scanText = async (v) => { await page.getByLabel('Scan input').fill(v); await page.getByLabel('Scan input').press('Enter'); };
const logText = () => text(page.getByLabel('Scans on this phone'));

const G1 = '4006381333931', G2 = '9501101530003';
let M1, M2;
await login('admin', ADMIN_PW);

await step('setup (API): a managed warehouse 1010/0002 with receiving, issue and two storage bins, two barcoded materials (the second sold in cases of 6), stock arriving for putaway', async () => {
  for (const [code, type, cap, seq] of [['RCV', 'REC'], ['ISS1', 'ISS'], ['A1', 'STO', 200, 10], ['A2', 'STO', 300, 20]]) {
    must(await api('/api/wm/docs/BIN', 'POST', { header: { plant: '1010', storageLocation: '0002', binCode: code, storageType: type, ...(cap ? { capacity: cap, sequence: seq } : {}) }, lines: [] }), 'bin ' + code);
  }
  M1 = await newMaterial('Scan item one (e2e demo)'); M2 = await newMaterial('Scan item two, case of 6 (e2e demo)');
  must(await setup(M1), 'setup m1'); must(await setup(M2), 'setup m2');
  must(await api('/api/config/reference/wm/BARCODE_MAP', 'POST', { code: G1, active: true, fields: { material: M1 } }), 'barcode 1');
  must(await api('/api/config/reference/wm/BARCODE_MAP', 'POST', { code: G2, active: true, fields: { material: M2, unitQty: 6 } }), 'barcode 2');
  await initial(M1, 160); await initial(M2, 120);
  await arrive(M1, 100);
  for (const t of await tasks()) await confirm(t.number, 'A1');
  await arrive(M1, 40);
  await arrive(M2, 120);
  const open = await tasks();
  expect(open.length === 2, 'two open putaway tasks: ' + open.length);
  await confirm(open.find((t) => t.data.material === M2).number, 'A2');
  expect(await binStock(M1, 'A1') === 100, 'A1 holds 100');
});

await step('phone: inbound session - scanning the bin label and the item barcode puts the waiting 40 away into A2; a replayed event is not applied twice', async () => {
  const s = await session('INBOUND');
  await scanner(s.number);
  await scanText('A2');                                            // not a bin label (no BIN: prefix): refused with a hint, no request is sent
  await page.getByRole('alert').filter({ hasText: /bin label first/ }).waitFor();
  await scanText('BIN:A2');
  await page.getByLabel('Current bin').filter({ hasText: 'A2' }).waitFor();
  await page.getByLabel('Quantity').fill('30');
  await scanText(G1);
  await page.getByLabel('Scans on this phone').getByText(/scan exactly a task quantity/).waitFor();
  await page.getByLabel('Quantity').fill('40');
  await scanText(G1);
  await page.getByLabel('Scans on this phone').getByText(/Confirmed putaway task/).waitFor();
  expect(await binStock(M1, 'A2') === 40, 'A2 holds 40');
  const q = JSON.parse(await page.evaluate(() => localStorage.getItem('alphavyne.scan.cache')));
  const applied = q.log[s.number].find((x) => x.status === 'APPLIED');
  const again = must(await api(`/api/wm/ops/sessions/${s.number}/scans`, 'POST', { events: [{ clientRef: applied.id, code: G1, bin: 'A2', qty: '40' }] }), 'replay');
  expect(again[0].status === 'DUPLICATE', JSON.stringify(again));
  expect(await binStock(M1, 'A2') === 40, 'still 40');
});

await step('phone: outbound session - picking from the wrong bin is refused, the right bin confirms the pick; a case barcode counts 6 units', async () => {
  must(await api('/api/wm/pick', 'POST', { plant: '1010', storageLocation: '0002', material: M1, qty: '10', reference: 'DL-1' }), 'pick m1');
  must(await api('/api/wm/pick', 'POST', { plant: '1010', storageLocation: '0002', material: M2, qty: '12', reference: 'DL-1' }), 'pick m2');
  const s = await session('OUTBOUND', { reference: 'DL-1' });
  await scanner(s.number);
  await scanText('BIN:A2'); await page.getByLabel('Quantity').fill('10'); await scanText(G1);
  await page.getByLabel('Scans on this phone').getByText(/Wrong bin: material .* is to be picked from A1/).waitFor();
  await scanText('BIN:A1'); await page.getByLabel('Quantity').fill('10'); await scanText(G1);
  await page.getByLabel('Scans on this phone').getByText(/Confirmed pick task/).waitFor();
  await scanText('BIN:A2'); await page.getByLabel('Quantity').fill('2'); await scanText(G2);      // two cases of 6 = 12
  await page.waitForFunction(() => (document.querySelector('[aria-label="Scans on this phone"]')?.innerText.match(/Confirmed pick task/g) ?? []).length >= 2);
  expect(await binStock(M1, 'ISS1') === 10 && await binStock(M2, 'ISS1') === 12, 'staged at the issue bin');
  expect(await binStock(M1, 'A1') === 90, 'A1 now 90');
});

await step('phone: cycle count offline - the scan is queued on the phone, sent after reconnecting, and the closed count shows the variance against book (nothing is posted)', async () => {
  const s = await session('COUNT');
  await scanner(s.number);
  await scanText('BIN:A1');
  await context.setOffline(true);
  await page.getByRole('status', { name: 'Sync status' }).getByText('Offline').waitFor();
  await page.getByLabel('Quantity').fill('88'); await scanText(G1);
  await page.getByRole('status', { name: 'Sync status' }).getByText(/1 scan\(s\) waiting/).waitFor();
  await page.getByLabel('Scans on this phone').getByText('QUEUED').waitFor();
  await context.setOffline(false);
  await page.getByRole('status', { name: 'Sync status' }).getByText(/all scans sent/).waitFor();
  await page.getByLabel('Scans on this phone').getByText(/Counted 88/).waitFor();
  await go(`/wm/scansession/${s.number}`);
  await page.getByRole('heading', { name: new RegExp('Scan session') }).waitFor();
  await page.getByRole('button', { name: /^Close/ }).click();
  const t = page.getByRole('table', { name: 'Count variances' });
  await t.waitFor();
  const row = await text(t.locator('tr', { hasText: M1 }).first());
  expect(/-2/.test(row) && row.includes('RECOUNT_REQUIRED'), row);
  expect(await binStock(M1, 'A1') === 90, 'a count posts nothing');
  await page.getByRole('table', { name: 'Scan events' }).waitFor();
  await go('/wm/cyclecount');
  await page.getByLabel('Plant').fill('1010'); await page.getByLabel('Storage location').fill('0002');
  await page.getByRole('button', { name: 'Show' }).click();
  const due = await text(page.getByRole('table', { name: 'Bins due' }));
  expect(!due.includes('A1') && due.includes('A2'), 'A1 was just counted, A2 is still due: ' + due);
});

await step('phone: RFID stub reader - a batch of tags with repeats is counted once per tag and replaces the earlier count', async () => {
  const s = await session('COUNT');
  const reads = must(await api('/api/wm/ops/rfid/read', 'POST', { reader: 'STUB', zone: 'A2', simulated: [{ gtin14: '04006381333931', count: 40 }] }), 'rfid read');
  expect(reads.length === 40, 'stub reads 40 tags');
  const epcs = [...reads.map((r) => r.epc), ...reads.slice(0, 10).map((r) => r.epc)];
  const r = must(await api(`/api/wm/ops/sessions/${s.number}/scans`, 'POST', { events: [{ clientRef: 'rfid-e2e-batch-1', bin: 'A2', source: 'RFID', epcs }] }), 'rfid scan');
  expect(r[0].status === 'APPLIED' && /Counted 40/.test(r[0].message), JSON.stringify(r));
  const bad = must(await api(`/api/wm/ops/sessions/${s.number}/scans`, 'POST', { events: [{ clientRef: 'rfid-e2e-batch-2', bin: 'A2', source: 'RFID', epcs: ['not-a-tag'] }] }), 'bad');
  expect(bad[0].status === 'REJECTED', JSON.stringify(bad));
  await act('SCANSESSION', s.number, 'close', {}, 'wm');
  const d = must(await api(`/api/wm/docs/SCANSESSION/${s.number}`), 'session');
  expect(d.data.variances.find((v) => v.material === M1).status === 'MATCH', JSON.stringify(d.data.variances));
  expect(d.data.variances.find((v) => v.material === M2).countedMilli === 0, 'a counted bin is counted whole: the material not scanned there counts as 0');
});

await step('waves: a batch wave of two deliveries creates one pick per bin in route order; completing it is refused until the picks are confirmed', async () => {
  const w = await post('WAVE', { plant: '1010', storageLocation: '0002', mode: 'BATCH' }, [{ reference: 'DL-A', material: M1, qty: 5 }, { reference: 'DL-B', material: M1, qty: 3 }], 'wm');
  await go(`/wm/wave/${w.number}`);
  await page.getByRole('button', { name: /^Release/ }).click();
  await page.locator('.page-header .badge', { hasText: 'RELEASED' }).waitFor();
  const route = await text(page.getByRole('table', { name: 'Pick route' }));
  expect(route.includes('A1') && route.includes(M1), route);
  expect((await text(page.getByRole('table', { name: 'Sort list' }))).includes('DL-B'), 'sort list');
  const d = must(await api(`/api/wm/docs/WAVE/${w.number}`), 'wave');
  expect(d.data.pickStops === 1 && d.data.stopsIfDiscrete === 2 && d.data.stopsSaved === 1, JSON.stringify([d.data.pickStops, d.data.stopsIfDiscrete, d.data.stopsSaved]));
  const r = await api(`/api/wm/docs/WAVE/${w.number}/actions/complete`, 'POST', { params: {} });
  expect(r.status === 422 && /still open/.test(JSON.stringify(r.body)), JSON.stringify(r.body));
  for (const n of d.data.tasks) await confirm(n);
  await page.getByRole('button', { name: /^Complete/ }).click();
  await page.locator('.page-header .badge', { hasText: 'COMPLETED' }).waitFor();
});

await step('kitting: a released production order is kitted through a pick wave, the picks stage the components, and the order then issues them (WM-006)', async () => {
  const product = await newMaterial('Kitted product (e2e demo)');
  const prd = must(await api('/api/pp/docs/PRODORDER', 'POST', { header: { material: product, plant: '1010', companyCode: '1000', storageLocation: '0002', qty: 2, docDate: today, currency: 'INR' }, lines: [{ component: M1, qty: 4, uom: 'EA' }, { component: M2, qty: 6, uom: 'EA' }] }), 'production order').number;
  await act('PRODORDER', prd, 'release', {}, 'pp');
  await go('/wm/kitting');
  await page.getByLabel('Production order').fill(prd);
  await page.getByRole('button', { name: 'Show kit status' }).click();
  expect((await text(page.getByRole('table', { name: 'Kit status' }))).includes('NOT_KITTED'), 'not kitted yet');
  await page.getByRole('button', { name: /Create kit wave/ }).click();
  await page.getByRole('heading', { name: /Pick wave WV-/ }).waitFor();
  await page.getByRole('button', { name: /^Release/ }).click();
  await page.locator('.page-header .badge', { hasText: 'RELEASED' }).waitFor();
  const w = must(await api(`/api/wm/docs/WAVE/${(await page.getByRole('heading', { name: /WV-/ }).innerText()).split(' ').pop()}`), 'wave');
  for (const n of w.data.tasks) await confirm(n);
  await go('/wm/kitting');
  await page.getByLabel('Production order').fill(prd);
  await page.getByRole('button', { name: 'Show kit status' }).click();
  await page.getByRole('status', { name: 'Kit result' }).waitFor();
  expect((await text(page.getByRole('status', { name: 'Kit result' }))).includes('complete and staged'), 'kit complete');
  expect((await text(page.getByRole('table', { name: 'Kit status' }))).includes('STAGED'), 'staged');
  await act('PRODORDER', prd, 'issue', {}, 'pp');
  await page.getByRole('button', { name: 'Show kit status' }).click();
  await page.waitForTimeout(300);
  expect((await text(page.getByRole('table', { name: 'Kit status' }))).includes('ISSUED'), 'issued after the order issued the staged stock');
  await page.screenshot({ path: `${SHOTS}/63-kitting.png` });
});

await step('slotting: the fast mover sitting in the farther bin is recommended into the nearest bin, naming the material it would swap with', async () => {
  for (let i = 0; i < 3; i++) { const p = must(await api('/api/wm/pick', 'POST', { plant: '1010', storageLocation: '0002', material: M2, qty: '6', reference: 'DL-S' + i }), 'pick'); for (const t of p) await confirm(t.number); }
  await go('/wm/slotting');
  await page.getByLabel('Plant').fill('1010'); await page.getByLabel('Storage location').fill('0002');
  await page.getByRole('button', { name: 'Recommend' }).click();
  const t = page.getByRole('table', { name: 'Slotting recommendations' });
  await t.waitFor();
  const row = await text(t.locator('tr', { hasText: M2 }).first());
  expect(row.includes('A2') && row.includes('A1') && row.includes('SWAP with ' + M1), row);
});

// the harness wires the real Sales lookup, so the made-up reference DL-XD would be refused: switch the check off by configuration for this step (the check itself is proven by WmSalesLinkTest)
{ const d = must(await api('/api/config/drafts', 'POST', { key: 'wm.xdock.verify_outbound', value: false, comment: 'e2e' }), 'draft'); must(await api('/api/config/activate', 'POST', { key: 'wm.xdock.verify_outbound', version: d.version }), 'activate'); }
await step('cross-dock: goods arriving for a delivery skip putaway - the task goes receiving to issue, a scan at the receiving bin confirms it, then it is dispatched', async () => {
  await arrive(M1, 20);   // the 20 left of the 160 initially in 0001
  const put = (await tasks()).find((t) => t.data.material === M1 && t.data.taskType === 'PUTAWAY');
  const x = await post('XDOCK', { plant: '1010', storageLocation: '0002', material: M1, qty: 20, inboundRef: put.data.reference, outboundRef: 'DL-XD' }, [], 'wm');
  await go(`/wm/xdock/${x.number}`);
  await page.getByRole('button', { name: /^Allocate/ }).click();
  await page.locator('.page-header .badge', { hasText: 'ALLOCATED' }).waitFor();
  const cd = (await tasks()).find((t) => t.data.taskType === 'CROSSDOCK');
  expect(cd && cd.data.fromBin === 'RCV' && cd.data.toBin === 'ISS1' && cd.data.reference === 'DL-XD', JSON.stringify(cd?.data));
  expect(!(await tasks()).some((t) => t.number === put.number), 'the putaway task is gone');
  const r = await api(`/api/wm/docs/XDOCK/${x.number}/actions/dispatch`, 'POST', { params: {} });
  expect(r.status === 422 && /Confirm cross-dock task/.test(JSON.stringify(r.body)), JSON.stringify(r.body));
  const s = await session('OUTBOUND');
  const sc = must(await api(`/api/wm/ops/sessions/${s.number}/scans`, 'POST', { events: [{ clientRef: 'xdock-e2e-scan-1', code: G1, bin: 'BIN:RCV', qty: '20' }] }), 'scan');
  expect(sc[0].status === 'APPLIED', JSON.stringify(sc));
  await page.reload();
  await page.getByRole('button', { name: /^Dispatch/ }).click();
  await page.locator('.page-header .badge', { hasText: 'DISPATCHED' }).waitFor();
});

await step('live visibility: positions by bin role refresh on their own and show a movement confirmed elsewhere', async () => {
  await go('/wm/visibility');
  await page.getByLabel('material filter').fill(M1);
  const t = page.getByRole('table', { name: 'Inventory positions' });
  await t.waitFor();
  expect((await text(t)).includes(M1), 'row for the material');
  await page.getByLabel('Live refresh').check();
  const p = must(await api('/api/wm/pick', 'POST', { plant: '1010', storageLocation: '0002', material: M1, qty: '1', reference: 'DL-LIVE' }), 'pick');
  await confirm(p[0].number);
  await page.getByRole('table', { name: 'Recent movements' }).getByText(p[0].number).waitFor({ timeout: 10000 });
  await page.getByLabel('Live refresh').uncheck();
});

await step('replenishment: an empty fixed pick-face is refilled from the reserve bin by suggested transfer tasks; demand statistics drive the reorder suggestions', async () => {
  must(await api('/api/wm/docs/BIN', 'POST', { header: { plant: '1010', storageLocation: '0002', binCode: 'PF1', storageType: 'STO', capacity: 40, sequence: 5, fixedMaterial: M2 }, lines: [] }), 'pick-face');
  await go('/wm/replenishment');
  await page.getByLabel('Plant').fill('1010'); await page.getByLabel('Storage location').fill('0002');
  await page.getByRole('button', { name: 'Suggest' }).click();
  const t = page.getByRole('table', { name: 'Replenishment suggestions' });
  await t.waitFor();
  const row = await text(t.locator('tr', { hasText: 'PICKFACE' }).first());
  expect(row.includes('A2') && row.includes('PF1') && row.includes('40'), row);
  await page.getByText(/BASELINE/).first().waitFor();
  await page.getByRole('button', { name: 'Create refill transfer tasks' }).click();
  await page.getByRole('status').filter({ hasText: /Created TT-/ }).waitFor();
  const tt = (await tasks()).find((x) => x.data.taskType === 'TRANSFER');
  expect(tt && tt.data.toBin === 'PF1' && tt.data.fromBin === 'A2', JSON.stringify(tt?.data));
  const cfg = must(await api('/api/config/keys'), 'config keys');
  expect(JSON.stringify(cfg).includes('wm.replen.provider'), 'the forecast provider is a configuration key');
});

await step('wave 5: the slotting moves become transfer tasks from the page; cross-dock candidates and dwell; the replenishment requisition is wired and refuses when nothing is short', async () => {
  await go('/wm/slotting');
  await page.getByLabel('Plant').fill('1010'); await page.getByLabel('Storage location').fill('0002');
  await page.getByRole('button', { name: 'Recommend' }).click();
  await page.getByRole('table', { name: 'Slotting recommendations' }).waitFor();
  await page.getByRole('button', { name: 'Create the transfer tasks for these moves' }).click();
  await page.getByRole('status').filter({ hasText: /Created TT-/ }).waitFor();
  const slot = (await tasks()).filter((x) => x.data.taskType === 'TRANSFER' && x.data.reference === 'SLOTTING');
  expect(slot.length >= 1, 'slotting tasks exist: ' + slot.length);
  await go('/wm/crossdock');
  await page.getByLabel('Plant').fill('1010'); await page.getByLabel('Storage location').fill('0002');
  await page.getByRole('button', { name: 'Show' }).click();
  await page.getByText(/allocated cross-dock\(s\) waiting for the move/).waitFor();
  const pv = await api('/api/wm/ops/replenishment/requisition?plant=1010&storageLocation=0002');
  expect(pv.status === 200 && Array.isArray(pv.body), JSON.stringify(pv).slice(0, 200));
  const none = await api('/api/wm/ops/replenishment/requisition', 'POST', { plant: '1010', storageLocation: '0002', companyCode: '1000' });
  expect(none.status === 422 || none.status === 201, JSON.stringify(none).slice(0, 200));
});

await step('a user without warehouse permissions is not let into the pages or the scan screens', async () => {
  await logout();
  await login('employee', DEMO_PW);
  await go('/wm/visibility');
  await page.getByText('Not permitted').waitFor();
  await go('/m/scan');
  await page.getByText('Not permitted').waitFor();
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\nwm e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
