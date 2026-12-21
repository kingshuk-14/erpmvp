// Browser end-to-end of the invoice PDF and the GSTIN/PAN check (wave 8, WP-10): the download is unavailable while a17.invoice_pdf_enabled is off; with it on, a posted invoice with a typed CGST/SGST split downloads
// as a real PDF whose text shows the split, the place of supply, the SAC and the amount in words, an export invoice prints the LUT sentence and reference, never IRN or QR; the partner form warns about a wrong GSTIN and,
// when blocking, refuses it. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node invoicepdf.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
let CUST, MAT;
const mkInvoice = async (hdr, line) => {
  const o = await mk('/api/sd/docs/ORDER', { companyCode: '1000', customer: CUST, plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: MAT, qty: 10, uom: 'EA', unitPrice: 10000 }]);
  await act2('sd', 'ORDER', o.number, 'confirm');
  const dl = must(await api('/api/sd/deliveries/from-order', 'POST', { order: o.number }), 'delivery');
  await act2('sd', 'DELIVERY', dl.number, 'post_gi');
  const b = await mk('/api/sd/docs/BILLING', { companyCode: '1000', delivery: dl.number, docDate: today, ...hdr }, [{ dlLine: 1, qty: 10, ...line }]);
  return act2('sd', 'BILLING', b.number, 'post');
};
const pdfText = (buf) => [...buf.toString('latin1').matchAll(/\(((?:[^()\\]|\\.)*)\) Tj/g)].map((m) => m[1]).join(' ');
await login('admin', ADMIN_PW);
let B1;
await step('with the switch off the invoice page says printing is switched off and the endpoint refuses', async () => {
  CUST = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Invoice customer (e2e demo)', country: 'IN', city: 'Pune', roles: ['CUSTOMER'] }), 'customer').number;
  MAT = must(await api('/api/masterdata/materials', 'POST', { description: 'Widget (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'material').number;
  await mk('/api/mm/docs/MATPLANT', { material: MAT, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'FG' });
  const mv = await mk('/api/mm/docs/MOVE', { movementType: 'INITIAL_STOCK', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: MAT, qty: 100, unitPrice: 4000 }]);
  await act2('mm', 'MOVE', mv.number, 'post');
  B1 = await mkInvoice({ taxLayout: 'INTRA', placeOfSupply: '19' }, { taxAmount: 18000, cgstAmount: 9000, sgstAmount: 9000, sac: '998313' });
  await go('/sd/billing/' + B1.number);
  await page.getByText('Invoice print is switched off').waitFor();
  const r = await api(`/api/sd/billings/${B1.number}/invoice.pdf`);
  expect(r.status === 422, 'refused: ' + r.status);
});
await step('a split that does not add up is refused with a plain message', async () => {
  const o = await mk('/api/sd/docs/ORDER', { companyCode: '1000', customer: CUST, plant: '1010', storageLocation: '0001', docDate: today, currency: 'INR' }, [{ material: MAT, qty: 10, uom: 'EA', unitPrice: 10000 }]);
  await act2('sd', 'ORDER', o.number, 'confirm');
  const dl = must(await api('/api/sd/deliveries/from-order', 'POST', { order: o.number }), 'delivery');
  await act2('sd', 'DELIVERY', dl.number, 'post_gi');
  const r = await api('/api/sd/docs/BILLING', 'POST', { header: { companyCode: '1000', delivery: dl.number, docDate: today, taxLayout: 'INTRA' }, lines: [{ dlLine: 1, qty: 10, taxAmount: 18000, cgstAmount: 9000, sgstAmount: 8000 }] });
  expect(r.status === 422 && JSON.stringify(r.body).includes('must equal the tax on the line'), r.status + ' ' + JSON.stringify(r.body).slice(0, 300));
});
await step('switch on: the button downloads a real PDF with the typed CGST and SGST, the place of supply, the SAC and the amount in words', async () => {
  await setting('a17.invoice_pdf_enabled', true);
  await setting('a17.invoice.supplier_name', 'Alphaxine Demo Pvt Ltd');
  await setting('a17.invoice.supplier_state_code', '19');
  await go('/sd/billing/' + B1.number);
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Download invoice PDF' }).click()]);
  expect(dl.suggestedFilename() === `invoice-${B1.number}.pdf`, dl.suggestedFilename());
  const path = await dl.path();
  const buf = (await import('node:fs')).readFileSync(path);
  expect(buf.slice(0, 5).toString() === '%PDF-', 'not a PDF');
  const t = pdfText(buf);
  expect(t.includes('CGST') && t.includes('SGST') && !t.includes('IGST') && t.includes('998313') && t.includes('Place of supply: 19') && t.includes('Rupees One Thousand One Hundred Eighty Only') && t.includes('Alphaxine Demo Pvt Ltd'), t.slice(0, 600));
  expect(!/IRN|QR/.test(t), 'no IRN or QR');
});
await step('an export invoice prints the LUT sentence with its reference', async () => {
  const b = await mkInvoice({ exportSupply: true, lutRef: 'AD1234567890', taxLayout: 'NONE' }, { taxAmount: 0 });
  const r = must(await api(`/api/sd/billings/${b.number}/invoice.pdf`), 'pdf');
  const t = pdfText(Buffer.from(r.base64, 'base64')).replace(/ +/g, ' ');
  expect(t.includes('LUT reference: AD1234567890') && t.includes('not for payment of IGST'), t.slice(0, 600));
});
await step('a layout that contradicts the place of supply shows a warning next to the button', async () => {
  const b = await mkInvoice({ taxLayout: 'INTRA', placeOfSupply: '27' }, { taxAmount: 18000, cgstAmount: 9000, sgstAmount: 9000 });
  await go('/sd/billing/' + b.number);
  await page.getByText('The place of supply points to integrated tax').waitFor();
});
await step('GSTIN check: off by default, the form accepts anything', async () => {
  await go('/admin/masterdata');
  await page.getByLabel('Tax ID').fill('garbage');
  await page.getByLabel('Tax ID').blur();
  expect(await page.getByRole('status', { name: 'GSTIN and PAN check' }).count() === 0, 'no hint while the check is off');
});
await step('check on: a wrong check character is flagged in plain words, a correct GSTIN is not', async () => {
  await setting('a15.validation.enabled', true);
  await go('/admin/masterdata');
  await page.getByLabel('Tax ID').fill('27AAPFU0939F1ZA');
  await page.getByLabel('Tax ID').blur();
  const hint = page.getByRole('status', { name: 'GSTIN and PAN check' });
  await hint.waitFor();
  expect((await text(hint)).includes('check character'), await text(hint));
  await page.getByLabel('Tax ID').fill('27AAPFU0939F1ZV');
  await page.getByLabel('Tax ID').blur();
  await hint.waitFor({ state: 'detached' });
});
await step('blocking on: creating a partner with a wrong GSTIN is refused, with a correct one it is created', async () => {
  await setting('a15.validation.blocking', true);
  await go('/admin/masterdata');
  const form = page.getByRole('form', { name: 'New business partner' });
  await form.getByLabel('Name').fill('Blocked Co (e2e demo)');
  await form.getByLabel('Tax ID').fill('27AAPFU0939F1ZA');
  await form.getByLabel('E-mail').fill('');
  await form.getByLabel('CUSTOMER').check();
  await form.getByRole('button', { name: 'Create' }).click();
  await page.getByText('check character').first().waitFor();
  await form.getByLabel('Tax ID').fill('27AAPFU0939F1ZV');
  await form.getByRole('button', { name: 'Create' }).click();
  await page.getByText('Business partner created.').waitFor();
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ').slice(0, 400)); });
await browser.close();
console.log(`${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
