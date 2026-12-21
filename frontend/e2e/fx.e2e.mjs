// Browser end-to-end of foreign-currency sales (wave 8, WP-06): refused while sd.fx.enabled is off; with it on a USD order carries its typed rate and INR value, credit exposure is in INR, the invoice posts at its own rate,
// a USD receipt at another rate shows the realised gain per invoice, and a USD bank account shows its USD balance next to the INR one. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node fx.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const mk = async (path, header, lines) => must(await api(path, 'POST', { header, lines: lines ?? [] }), path);
const act2 = async (mod, kind, n, a, params = {}) => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);
const setting = async (key, value) => { const d = must(await api('/api/config/drafts', 'POST', { key, value, comment: 'e2e' }), 'draft ' + key); must(await api('/api/config/activate', 'POST', { key, version: d.version }), 'activate ' + key); };
let CUST = [], MAT, INV = [];
await login('admin', ADMIN_PW);
await step('with the switch off a USD order is refused with the old message', async () => {
  CUST = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'FX customer (e2e demo)', country: 'IN', roles: ['CUSTOMER'] }), 'customer').number;
  MAT = must(await api('/api/masterdata/materials', 'POST', { description: 'Widget (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'material').number;
  await mk('/api/mm/docs/MATPLANT', { material: MAT, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'FG' });
  const mv = await mk('/api/mm/docs/MOVE', { movementType: 'INITIAL_STOCK', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: MAT, qty: 100, unitPrice: 4000 }]);
  await act2('mm', 'MOVE', mv.number, 'post');
  const r = await api('/api/sd/docs/ORDER', 'POST', { header: { companyCode: '1000', customer: CUST, plant: '1010', storageLocation: '0001', docDate: today, currency: 'USD', rate: '83.5' }, lines: [{ material: MAT, qty: 2, uom: 'EA', unitPrice: 50000 }] });
  expect(r.status === 422 && JSON.stringify(r.body).includes('not supported yet'), 'refused: ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300));
});
await step('switch on; a USD order shows its typed rate, the dollar amount and the rupee value on the order page', async () => {
  await setting('sd.fx.enabled', true);
  const o = await mk('/api/sd/docs/ORDER', { companyCode: '1000', customer: CUST, plant: '1010', storageLocation: '0001', docDate: today, currency: 'USD', rate: '83.5' }, [{ material: MAT, qty: 2, uom: 'EA', unitPrice: 50000 }]);
  await go('/sd/order/' + o.number);
  const box = page.getByLabel('Foreign currency');
  await box.waitFor();
  const t = await text(box);
  expect(t.includes('1 USD = 83.5 INR') && t.includes('$1,000.00') && t.includes('₹83,500.00') && t.includes('typed on the document'), 'foreign currency box: ' + t);
});
await step('credit exposure is the rupee value: a limit of 80,000.00 blocks a USD 1,000.00 order at 83.50 and the exposure is 83,500.00', async () => {
  const CUST2 = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'FX credit customer (e2e demo)', country: 'IN', roles: ['CUSTOMER'] }), 'customer').number;
  await ref('sd', 'CREDIT_PROFILE', CUST2, { limit: 8000000, mode: 'BLOCK' });
  const o = await mk('/api/sd/docs/ORDER', { companyCode: '1000', customer: CUST2, plant: '1010', storageLocation: '0001', docDate: today, currency: 'USD', rate: '83.5' }, [{ material: MAT, qty: 2, uom: 'EA', unitPrice: 50000 }]);
  const c = await act2('sd', 'ORDER', o.number, 'confirm');
  expect(c.data.creditStatus === 'BLOCKED' && Number(c.data.creditExposure) === 8350000, 'exposure in INR: ' + JSON.stringify(c.data).slice(0, 300));
});
await step('an invoice at 84.00 posts INR 84,000.00 for USD 1,000.00 and its page shows both', async () => {
  const o = await mk('/api/sd/docs/ORDER', { companyCode: '1000', customer: CUST, plant: '1010', storageLocation: '0001', docDate: today, currency: 'USD', rate: '83.5' }, [{ material: MAT, qty: 2, uom: 'EA', unitPrice: 50000 }]);
  await act2('sd', 'ORDER', o.number, 'confirm');
  const dl = must(await api('/api/sd/deliveries/from-order', 'POST', { order: o.number }), 'delivery');
  await act2('sd', 'DELIVERY', dl.number, 'post_gi');
  const b = await mk('/api/sd/docs/BILLING', { companyCode: '1000', delivery: dl.number, docDate: today, rate: '84' }, [{ dlLine: 1, qty: 2 }]);
  const posted = await act2('sd', 'BILLING', b.number, 'post');
  INV = { billing: b.number, fi: posted.data.fiNumber };
  await go('/sd/billing/' + b.number);
  const t = await text(page.getByLabel('Foreign currency'));
  expect(t.includes('1 USD = 84 INR') && t.includes('₹84,000.00') && t.includes('$1,000.00'), t);
});
await step('a USD 1,000.00 receipt at 85.00 clears the invoice and the receipt page lists a realised gain of 1,000.00 on that invoice', async () => {
  const r = must(await api('/api/finance/docs/CUSTRECEIPT', 'POST', { header: { companyCode: '1000', customer: CUST, postingDate: today, currency: 'USD', amount: 100000, rate: '85' }, lines: [] }), 'receipt');
  await act2('finance', 'CUSTRECEIPT', r.number, 'post');
  const done = await act2('finance', 'CUSTRECEIPT', r.number, 'apply', { documents: INV.fi });
  expect(Number(done.data.unapplied) === 0, JSON.stringify(done.data).slice(0, 300));
  await go('/finance/docs/custreceipt/' + r.number);
  const tbl = page.getByRole('table', { name: 'Realised exchange differences' });
  await tbl.waitFor();
  const t = await text(tbl);
  expect(t.includes(INV.fi) && t.includes('₹84,000.00') && t.includes('₹85,000.00') && t.includes('₹1,000.00') && t.includes('Gain'), t);
  const st = must(await api(`/api/sd/billings/${INV.billing}/payment-status`), 'status');
  expect(st.status === 'PAID', JSON.stringify(st));
});
await step('a bank account in USD shows its USD balance next to the INR balance in the treasury page', async () => {
  await ref('fi', 'TREASURY_ACCOUNT', '160200', { companyCode: '1000', name: 'USD collection account (e2e demo)', currency: 'USD' });
  await go('/finance/treasury');
  const tbl = page.getByRole('table', { name: 'Cash accounts' });
  await tbl.waitFor();
  const t = await text(tbl);
  expect(t.includes('USD 1,000.00') && t.includes('Balance in account currency'), t);
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ').slice(0, 400)); });
await browser.close();
console.log(`${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
