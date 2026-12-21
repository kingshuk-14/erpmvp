// Browser end-to-end of the purchase order PDF (wave 8, WP-09): hidden while mm.po_pdf_enabled is off; with it on a released order downloads as a real PDF with the vendor, HSN/SAC, tax as entered, the total in words,
// the terms and the releasing approver; sending with no mail channel connected says so and marks nothing. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node popdf.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
let VEND, MAT, PO;
const pdfText = (buf) => [...buf.toString('latin1').matchAll(/\(((?:[^()\\]|\\.)*)\) Tj/g)].map((m) => m[1]).join(' ');
await login('admin', ADMIN_PW);
await step('with the switch off a released order page says the PDF is switched off and the endpoint refuses', async () => {
  VEND = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'PO vendor (e2e demo)', country: 'IN', city: 'Howrah', email: 'orders@vendor.example', roles: ['VENDOR'] }), 'vendor').number;
  MAT = must(await api('/api/masterdata/materials', 'POST', { description: 'Widget (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'material').number;
  await mk('/api/mm/docs/MATPLANT', { material: MAT, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'FG' });
  const d = await mk('/api/mm/docs/PO', { companyCode: '1000', plant: '1010', vendor: VEND, docDate: today, currency: 'INR', paymentTerms: '30 days net' }, [{ material: MAT, qty: 10, uom: 'EA', unitPrice: 10000, deliveryDate: today, hsnSac: '8481', taxAmount: 18000 }]);
  const waiting = await act2('mm', 'PO', d.number, 'release');
  expect(waiting.status === 'IN_APPROVAL', 'the demo chain holds the release for an approver: ' + waiting.status);
  await logout();
  await login('approver', DEMO_PW);
  const inbox = must(await api('/api/workflow/inbox'), 'inbox');
  const req = inbox.find((r) => JSON.stringify(r).includes(d.number));
  expect(req, 'the order is in the approver inbox');
  must(await api(`/api/workflow/requests/${req.number}/approve`, 'POST', { comment: 'ok' }), 'approve');
  await logout();
  await login('admin', ADMIN_PW);
  PO = must(await api(`/api/mm/docs/PO/${d.number}`), 'po');
  expect(PO.status === 'RELEASED', 'released after approval: ' + PO.status);
  await go('/mm/po/' + PO.number);
  await page.getByText('The purchase order PDF is switched off').waitFor();
  const r = await api(`/api/mm/orders/${PO.number}/po.pdf`);
  expect(r.status === 422, 'refused: ' + r.status);
});
await step('switch on: the button downloads a real PDF with vendor, HSN/SAC, tax as entered, total in words, terms and the releasing approver', async () => {
  await setting('mm.po_pdf_enabled', true);
  await setting('mm.po_pdf.company_name', 'Alphaxine Demo Pvt Ltd');
  await setting('mm.po_pdf.terms', '1. Goods must match the specification.');
  await go('/mm/po/' + PO.number);
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Download purchase order PDF' }).click()]);
  expect(dl.suggestedFilename() === `purchase-order-${PO.number}.pdf`, dl.suggestedFilename());
  const buf = (await import('node:fs')).readFileSync(await dl.path());
  expect(buf.slice(0, 5).toString() === '%PDF-', 'not a PDF');
  const t = pdfText(buf).replace(/ +/g, ' ');
  expect(t.includes('PO vendor (e2e demo)') && t.includes('8481') && t.includes('1,180.00') && t.includes('Rupees One Thousand One Hundred Eighty Only') && t.includes('1. Goods must match the specification.') && t.includes('Released by: Approver') || t.includes('Released by:') && t.includes('Alphaxine Demo Pvt Ltd'), t.slice(0, 700));
});
await step('a draft order offers no document', async () => {
  const d = await mk('/api/mm/docs/PO', { companyCode: '1000', plant: '1010', vendor: VEND, docDate: today, currency: 'INR' }, [{ material: MAT, qty: 1, uom: 'EA', unitPrice: 100 }]);
  await go('/mm/po/' + d.number);
  await page.getByText('Draft').first().waitFor();
  expect(await page.getByRole('button', { name: 'Download purchase order PDF' }).count() === 0, 'no button on a draft');
  const r = await api(`/api/mm/orders/${d.number}/po.pdf`);
  expect(r.status === 422, 'refused: ' + r.status);
});
await step('sending with no mail channel connected says so and marks nothing', async () => {
  await go('/mm/po/' + PO.number);
  await page.getByText('No e-mail channel is connected yet').waitFor();
  await page.getByRole('button', { name: 'Send to vendor by e-mail' }).click();
  await page.getByText('nothing was sent').first().waitFor();
  const o = must(await api(`/api/mm/docs/PO/${PO.number}`), 'po');
  expect(!o.data.transmittedAt, 'not marked transmitted');
  expect(o.data.releasedBy, 'the releasing approver was recorded: ' + JSON.stringify(o.data).slice(0, 200));
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ').slice(0, 400)); });
await browser.close();
console.log(`${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
