// Browser end-to-end of TDS payable (wave 8, WP-03): with a signed TEST code (arbitrary numbers, not statutory) a payment run withholds at the payment, the register and the challan show it, a challan above the open payable is refused,
// a payee without a valid PAN is paid at the higher rate (A-720: 2000 basis points, net of it) and lands on the Finance exception list, and the data extract is labelled. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node tdspayable.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const later = new Date(Date.now() + 90 * 86400000).toISOString().slice(0, 10);
let V1, V2, MAT, PO1, PO2, RUN;
const approve = async (docNo) => {
  const tok = await page.evaluate(async (pw) => { const r = await fetch('/api/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: 'approver', password: pw }) }); return (await r.json()).token; }, DEMO_PW);
  const as = (path, method = 'GET', body) => page.evaluate(async ([p, m, b, t]) => { const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined }); return { status: r.status, body: await r.json().catch(() => null) }; }, [path, method, body, tok]);
  const inbox = must(await as('/api/workflow/inbox'), 'inbox');
  const req = inbox.find((r) => JSON.stringify(r).includes(docNo));
  expect(!!req, 'approval request for ' + docNo + ': ' + JSON.stringify(inbox).slice(0, 300));
  must(await as(`/api/workflow/requests/${req.number ?? req.id}/approve`, 'POST', { comment: 'ok' }), 'approve');
};
const buy = async (vendor, po, no, qty) => {
  const iv = await mk('/api/mm/docs/IV', { companyCode: '1000', po, vendor, invoiceNumber: no, invoiceDate: today, docDate: today, currency: 'INR', grossAmount: qty * 1000 }, [{ poLine: 1, qty, unitPrice: 1000 }]);
  await act2('mm', 'IV', iv.number, 'post');
};
const order = async (vendor) => {
  const p = await mk('/api/mm/docs/PO', { companyCode: '1000', plant: '1010', vendor, docDate: today, currency: 'INR' }, [{ material: MAT, qty: 100, uom: 'EA', unitPrice: 1000 }]);
  await act2('mm', 'PO', p.number, 'release');
  await approve(p.number);
  const gr = await mk('/api/mm/docs/GR', { companyCode: '1000', plant: '1010', storageLocation: '0001', po: p.number, docDate: today }, [{ poLine: 1, qty: 100 }]);
  await act2('mm', 'GR', gr.number, 'post');
  return p.number;
};
await login('admin', ADMIN_PW);
await step('set-up: two vendors, a signed TEST code of 10 percent, the payable switch on; V1 has a valid PAN, V2 has none', async () => {
  V1 = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'TDS vendor A (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'v1').number;
  V2 = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'TDS vendor B (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'v2').number;
  MAT = must(await api('/api/masterdata/materials', 'POST', { description: 'Widget (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'material').number;
  await mk('/api/mm/docs/MATPLANT', { material: MAT, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'FG' });
  PO1 = await order(V1); PO2 = await order(V2);
  await ref('fi', 'TDSCODE', 'E2E-PAY', { name: 'E2E payable test code (arbitrary, not statutory)', itAct2025Ref: 'E2E/PAY', rateBp: 1000, thresholdSingleMinor: 0, thresholdAggregateMinor: 0, thresholdBasis: 'ANY', baseRule: 'GROSS', effectiveFrom: '2026-01-01', signOffName: 'E2E reviewer', signOffDate: '2026-01-02' });
  await ref('fi', 'TDSPARTY', 'E2E-PV1', { companyCode: '1000', party: V1, direction: 'PAYABLE', tdsCode: 'E2E-PAY', validFrom: '2026-01-01', panAvailable: true, pan: 'AAAPA1234A' });
  await ref('fi', 'TDSPARTY', 'E2E-PV2', { companyCode: '1000', party: V2, direction: 'PAYABLE', tdsCode: 'E2E-PAY', validFrom: '2026-01-01', panAvailable: false });
  await setting('a15.pan.holder_letters', ['P']);   // a valid PAN needs the holder letters configured (the check fails closed without them)
  await setting('fi.tds.payable_enabled', true);
});
await step('the payment run withholds at the payment: the vendor without a valid PAN is paid net of the higher rate of 20 percent and goes on the exception list, the other is paid net of 10 percent', async () => {
  await buy(V1, PO1, 'E2E-A-1', 10); await buy(V2, PO2, 'E2E-B-1', 10);
  const r = must(await api('/api/finance/docs/PAYRUN', 'POST', { header: { companyCode: '1000', dueUntil: later, postingDate: today }, lines: [] }), 'run');
  const p = await act2('finance', 'PAYRUN', r.number, 'propose');
  const pa = p.data.payments.find((x) => x.vendor === V1), pb = p.data.payments.find((x) => x.vendor === V2);
  expect(p.data.payments.length === 2 && pa && Number(pa.tds) === 1000 && Number(pa.bank) === 9000, 'proposal vendor A: ' + JSON.stringify(p.data.payments));
  expect(pb && Number(pb.tds) === 2000 && Number(pb.bank) === 8000, 'vendor B at the higher rate 2000 bp, paid net: ' + JSON.stringify(p.data.payments));
  await act2('finance', 'PAYRUN', r.number, 'post');
  await approve(r.number);
  const done = must(await api(`/api/finance/docs/PAYRUN/${r.number}`), 'run');
  RUN = r.number;
  expect(Number(done.data.paid.find((x) => x.vendor === V1).tdsMinor) === 1000 && Number(done.data.paid.find((x) => x.vendor === V2).tdsMinor) === 2000, 'withheld 1000 and 2000: ' + JSON.stringify(done.data.paid));
  await go('/finance/tds');
  const reg = page.getByRole('table', { name: 'TDS payable register' });
  await reg.waitFor();
  const t = await text(reg);
  expect(t.includes(V1) && t.includes('E2E-PAY') && t.includes('10.00') && t.includes('Not deposited'), 'payable register row: ' + t);
  const exc = await text(page.getByRole('table', { name: 'TDS exceptions' }));
  expect(exc.includes(V2) && exc.includes('NO_VALID_PAN') && exc.includes('higher_rate_no_pan_bp'), 'exception for vendor B: ' + exc);
});
await step('a challan above the open payable is refused; one equal to it deposits and the register shows the challan', async () => {
  const yr = (await api(`/api/finance/tds/status?company=1000`)).body.taxYear;
  const q = (await api(`/api/finance/tds/status?company=1000`)).body.quarter;
  const h = { companyCode: '1000', tdsCode: 'E2E-PAY', taxYear: yr, quarter: q, challanNo: 'E2E-CH-1', bsrCode: '0000001', depositDate: today, currency: 'INR', amountMinor: 3001 };
  const bad = await api('/api/finance/docs/TDSCHALLAN', 'POST', { header: h, lines: [] });
  expect(bad.status >= 400 && JSON.stringify(bad.body).includes('exceeds the open payable'), 'over-allocation refused: ' + bad.status + JSON.stringify(bad.body).slice(0, 200));
  h.amountMinor = 3000;
  const c = must(await api('/api/finance/docs/TDSCHALLAN', 'POST', { header: h, lines: [] }), 'challan');
  const dep = await act2('finance', 'TDSCHALLAN', c.number, 'deposit');
  expect(dep.status === 'DEPOSITED', 'deposited: ' + dep.status);
  await go('/finance/tds');
  const t = await text(page.getByRole('table', { name: 'TDS payable register' }));
  expect(t.includes(c.number), 'the register shows the challan: ' + t);
  const rev = await api(`/api/finance/docs/PAYRUN/${RUN}/actions/reverse`, 'POST', { params: { reason: 'e2e' } });
  expect(rev.status >= 400 && JSON.stringify(rev.body).includes('deposited'), 'a run with a deposited withholding cannot be reversed: ' + rev.status);
});
await step('the data extract is labelled and has one row per entry', async () => {
  await go('/finance/tds');
  await page.getByLabel('Extract tax year').fill((await api('/api/finance/tds/status?company=1000')).body.taxYear);
  const dl = page.waitForEvent('download');
  await page.getByRole('button', { name: /Download data extract for your filing tool/ }).click();
  const f = await dl;
  expect(/data-extract-for-your-filing-tool/.test(f.suggestedFilename()), f.suggestedFilename());
  const t = await text(page.getByLabel('TDS extract result'));
  expect(t.includes('data extract for your filing tool') && t.includes('2 row(s)'), t);
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
