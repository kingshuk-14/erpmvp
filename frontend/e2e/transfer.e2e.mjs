// Browser end-to-end of stock transfer depth in Materials: FIFO, batches, serial numbers, reservations, reorder proposals, ageing and expiry (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node stock transfer.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const DEMO_PW = 'demo-password-123';
const SHOTS = process.env.SHOTS ?? '/tmp/avb_w4/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(20000);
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

let M, STO;
await login('admin', ADMIN_PW);
await step('setup (API): a material valued in two plants with 40 pieces at 25.00 in plant 1010', async () => {
  must(await api('/api/org/units', 'POST', { type: 'PLANT', code: '1020', name: 'Second plant (e2e demo)', parentCode: '1000', country: 'IN', active: true }), 'plant 1020');
  M = await newMaterial('Transfer item (e2e demo)');
  must(await setup(M, {}), 'setup 1010');
  must(await setup(M, { plant: '1020' }), 'setup 1020');
  await initial(M, 40, 2500);
});
await step('warehouse: creates a stock transfer order of 15 pieces from plant 1010 to plant 1020 through the form and ships it', async () => {
  await go('/mm/sto/new');
  await page.locator('.content [aria-label^="Company code"]').first().selectOption('1000').catch(async () => { await page.locator('.content input[aria-label^="Company code"]').first().fill('1000'); });
  const sf = async (label, v) => { const s = page.locator(`.content select[aria-label^="${label}"]`).first(); try { await s.waitFor({ timeout: 7000 }); await s.selectOption(v); } catch { await page.locator(`.content input[aria-label^="${label}"]`).first().fill(v); } };
  await sf('Shipping plant', '1010');
  await page.locator('.content [aria-label^="Shipping storage location"]').first().fill('0001');
  await sf('Receiving plant', '1020');
  await page.locator('.content [aria-label^="Receiving storage location"]').first().fill('0001');
  await page.locator('.content [aria-label^="Date"]').first().fill(new Date().toISOString().slice(0, 10));
  await page.locator('.content [aria-label="Lines"] [aria-label^="Material"], .content table [aria-label^="Material"]').first().selectOption(M).catch(async () => { await page.locator('.content table [aria-label^="Material"]').first().fill(M); });
  await page.locator('.content table [aria-label^="Quantity"]').first().fill('15');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Stock transfer order STO-/ }).waitFor();
  STO = (await page.getByRole('heading', { name: /STO-/ }).innerText()).split(' ').pop();
  await page.getByRole('button', { name: /^Ship/ }).first().click();
  await page.getByText(/Ship \(goods go in transit\): done\./).waitFor();
  await page.locator('.page-header .badge', { hasText: 'SHIPPED' }).waitFor();
});
await step('the stock overview shows the goods in transit in the shipping plant and nothing yet in the target', async () => {
  const r = must(await api(`/api/mm/stock?material=${M}`), 'stock');
  const rows = Array.isArray(r) ? r : r.rows ?? [];
  const tr = rows.find((x) => x.plant === '1010' && x.storageLocation === 'TR');
  expect(tr && Number(tr.qtyMilli) === 15000, 'in transit 15 in TR of plant 1010: ' + JSON.stringify(rows).slice(0, 400));
  expect(!rows.some((x) => x.plant === '1020' && Number(x.qtyMilli) > 0), 'nothing received yet');
});
await step('warehouse: receiving the order books the goods into plant 1020 at their value', async () => {
  await go('/mm/sto/' + STO);
  await page.getByRole('button', { name: /^Receive/ }).first().click();
  await page.getByText(/Receive at the target: done\./).waitFor();
  await page.locator('.page-header .badge', { hasText: 'RECEIVED' }).waitFor();
  const rows = must(await api(`/api/mm/stock?material=${M}`), 'stock');
  const list = Array.isArray(rows) ? rows : rows.rows ?? [];
  const t = list.find((x) => x.plant === '1020' && x.storageLocation === '0001');
  expect(t && Number(t.qtyMilli) === 15000, 'received in 1020: ' + JSON.stringify(list).slice(0, 400));
  expect(Number(t.valuePlant) === 15 * 2500, 'value travelled with the goods: ' + t.valuePlant);
  expect(!list.some((x) => x.storageLocation === 'TR' && Number(x.qtyMilli) > 0), 'nothing left in transit');
});
await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
