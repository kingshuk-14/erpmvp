// Browser end-to-end of TDS receivable (wave 8, WP-02): empty and OFF by default; with a signed TEST code (arbitrary numbers, not statutory) a receipt short by the deduction clears the invoice and the ageing shows it gone,
// a receipt short by more than the tolerance clears nothing extra, raises an exception for Finance and leaves the residual open. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node tds.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
await step('the TDS screen starts empty and OFF: no code ships, the check says so', async () => {
  await go('/finance/tds');
  await page.getByRole('heading', { name: 'TDS receivable' }).waitFor();
  await page.getByLabel('TDS status').waitFor();
  const t = await text(page.locator('.content'));
  expect(/handling is\s*OFF/.test(t), 'TDS off by default: ' + t.slice(0, 300));
  expect(t.includes('0 code(s), 0 signed, 0 unsigned'), 'nothing ships: ' + t.slice(0, 400));
  await page.getByText('No open TDS exceptions.').waitFor();
  await page.getByText('No TDS has been booked.').waitFor();
});
await step('set-up: two customers with one invoice each (100.00, no separate tax), a signed TEST code of 10 percent, and the switch turned on', async () => {
  for (const n of ['A', 'B']) CUST.push(must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: `TDS customer ${n} (e2e demo)`, country: 'IN', roles: ['CUSTOMER'] }), 'customer').number);
  MAT = must(await api('/api/masterdata/materials', 'POST', { description: 'Widget (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'material').number;
  await mk('/api/mm/docs/MATPLANT', { material: MAT, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'FG' });
  const mv = await mk('/api/mm/docs/MOVE', { movementType: 'INITIAL_STOCK', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: MAT, qty: 100, unitPrice: 4000 }]);
  await act2('mm', 'MOVE', mv.number, 'post');
  for (const c of CUST) {
    const o = await mk('/api/sd/docs/ORDER', { companyCode: '1000', customer: c, plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: MAT, qty: 10, uom: 'EA', unitPrice: 10000 }]);
    await act2('sd', 'ORDER', o.number, 'confirm');
    const dl = must(await api('/api/sd/deliveries/from-order', 'POST', { order: o.number }), 'delivery');
    await act2('sd', 'DELIVERY', dl.number, 'post_gi');
    const b = must(await api('/api/sd/billings/from-delivery', 'POST', { delivery: dl.number }), 'billing');
    const posted = await act2('sd', 'BILLING', b.number, 'post');
    INV.push({ billing: b.number, fi: posted.data.fiNumber, gross: Number(posted.data.net) + Number(posted.data.tax ?? 0) });
  }
  expect(INV.every((i) => i.gross === 100000 && i.fi), 'invoices of 100000 minor units with an accounting document: ' + JSON.stringify(INV));
  await ref('fi', 'TDSCODE', 'E2E-TDS', { name: 'E2E test code (arbitrary, not statutory)', itAct2025Ref: 'E2E/TEST', rateBp: 1000, thresholdSingleMinor: 0, thresholdAggregateMinor: 0, thresholdBasis: 'ANY', baseRule: 'EX_GST', effectiveFrom: '2026-01-01', signOffName: 'E2E reviewer', signOffDate: '2026-01-02' });
  for (const [i, c] of CUST.entries()) await ref('fi', 'TDSPARTY', 'E2E-P' + i, { companyCode: '1000', party: c, direction: 'RECEIVABLE', tdsCode: 'E2E-TDS', validFrom: '2026-01-01', tan: 'E2ETAN001A' });
  await setting('fi.tds.enabled', true);
  await go('/finance/tds');
  const t = await text(page.getByLabel('TDS status'));
  expect(/handling is\s*ON/.test(t) && t.includes('1 code(s), 1 signed, 0 unsigned'), t);
  await page.getByText('The TDS configuration is consistent.').waitFor();
});
const receive = async (customer, amount, ref, inv) => {
  const r = must(await api('/api/finance/docs/CUSTRECEIPT', 'POST', { header: { companyCode: '1000', customer, postingDate: today, currency: 'INR', amount, bankReference: ref }, lines: [] }), 'receipt');
  await act2('finance', 'CUSTRECEIPT', r.number, 'post');
  return act2('finance', 'CUSTRECEIPT', r.number, 'apply', { documents: inv.fi });
};
await step('a receipt of 90 percent clears the invoice: TDS of 100.00 is booked, the register shows it, the ageing no longer lists the customer', async () => {
  const done = await receive(CUST[0], 90000, 'E2E 90 percent', INV[0]);
  expect(Number(done.data.unapplied) === 0, 'receipt fully applied: ' + JSON.stringify(done.data));
  const st = must(await api(`/api/sd/billings/${INV[0].billing}/payment-status`), 'status');
  expect(st.status === 'PAID', 'invoice is paid: ' + JSON.stringify(st));
  await go('/finance/tds');
  const reg = page.getByRole('table', { name: 'TDS register' });
  await reg.waitFor();
  const t = await text(reg);
  expect(t.includes(CUST[0]) && t.includes('E2E-TDS') && t.includes('100.00') && t.includes('1,000.00') || (t.includes('100.00') && t.includes('E2E/TEST')), 'register row: ' + t);
  expect(t.includes('2026-27'), 'tax year label: ' + t);
  const counters = await text(page.getByRole('table', { name: 'TDS threshold counters' }));
  expect(counters.includes(CUST[0]), 'threshold counter row: ' + counters);
  await page.getByText('No open TDS exceptions.').waitFor();
  await go('/finance/ageing/ar');
  await page.getByRole('heading', { name: 'Receivables ageing' }).waitFor();
  await page.getByText(CUST[1]).first().waitFor();
  const ageing = await text(page.getByRole('table', { name: 'Ageing' }));
  expect(!ageing.includes(CUST[0]), 'customer A has nothing open: ' + ageing);
});
await step('a receipt of 85 percent is outside the tolerance: nothing is written off, an exception goes to Finance and the residual stays open', async () => {
  const done = await receive(CUST[1], 85000, 'E2E 85 percent', INV[1]);
  expect(Number(done.data.unapplied) === 0, 'receipt applied as an ordinary partial payment: ' + JSON.stringify(done.data));
  const st = must(await api(`/api/sd/billings/${INV[1].billing}/payment-status`), 'status');
  expect(st.status === 'PARTIALLY_PAID', 'invoice stays open: ' + JSON.stringify(st));
  await go('/finance/tds');
  const exc = page.getByRole('table', { name: 'TDS exceptions' });
  await exc.waitFor();
  const t = await text(exc);
  expect(t.includes(CUST[1]) && t.includes('OUTSIDE_TOLERANCE') && t.includes('150.00') && t.includes('100.00'), 'exception with both numbers: ' + t);
  const reg = await text(page.getByRole('table', { name: 'TDS register' }));
  expect(!reg.includes(CUST[1]), 'no deduction booked for customer B: ' + reg);
  await go('/finance/ageing/ar');
  await page.getByRole('table', { name: 'Ageing' }).waitFor();
  const ageing = await text(page.getByRole('table', { name: 'Ageing' }));
  expect(ageing.includes(CUST[1]) && ageing.includes('150.00'), 'the 150.00 residual is still open: ' + ageing);
});
await step('the preview calculates from the signed table; a deduction entry cannot be created by hand', async () => {
  await go('/finance/tds');
  await page.getByLabel('TDS customer').fill(CUST[0]);
  await page.getByLabel('Invoice gross').fill('100000');
  await page.getByRole('button', { name: 'Calculate' }).click();
  const r = await text(page.getByLabel('TDS preview result'));
  expect(r.includes('100.00') && r.includes('1000 bp'), r);
  const h = await api('/api/finance/docs/TDSENTRY', 'POST', { header: { companyCode: '1000', party: CUST[0], direction: 'RECEIVABLE', tdsCode: 'E2E-TDS', taxYear: '2026-27', docDate: today, currency: 'INR', baseMinor: 1, rateBp: 1, deductedMinor: 1 }, lines: [] });
  expect(h.status >= 400, 'creating a TDS entry by hand is refused: ' + h.status);
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
