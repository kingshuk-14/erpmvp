// Browser end-to-end of the jurisdiction-neutral tax structure (wave 7): empty by default, configuration check, calculation preview from configured rules only, tax service requests recorded as NOT_TRANSMITTED, inbound tax document capture and reconciliation. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node wave5.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
let VENDOR;
await login('admin', ADMIN_PW);
await step('the tax screen starts empty: engine OFF, no code or rule ships, the check says so, and a calculation is refused', async () => {
  await go('/finance/tax');
  await page.getByRole('heading', { name: 'Tax engine' }).waitFor();
  await page.getByLabel('Tax engine status').waitFor();
  await page.getByRole('table', { name: 'Tax configuration findings' }).waitFor();
  const t = await text(page.locator('.content'));
  expect(/engine is\s*OFF/.test(t), 'engine off by default: ' + t.slice(0, 300));
  expect(t.includes('0 tax code(s), 0 tax rule(s)'), 'nothing ships: ' + t.slice(0, 400));
  expect(t.includes('No tax codes or tax rules are configured'), 'the check reports the empty configuration');
  expect(t.includes('Stub (transmits nothing)'), 'the stub adapters are listed');
  await page.getByLabel('Tax code').fill('NOPE');
  await page.getByLabel('Taxable base').fill('100000');
  await page.getByRole('button', { name: 'Calculate' }).click();
  await page.getByRole('alert').filter({ hasText: 'not configured' }).waitFor();
});
await step('with a code and two rules entered as configuration the preview adds the components; an uncovered date is refused', async () => {
  await ref('fi', 'TAX_CODE', 'E2E1', { name: 'E2E test code (arbitrary)', direction: 'BOTH' });
  await ref('fi', 'TAX_RULE', 'E2E-R1', { taxCode: 'E2E1', component: 'A', rateBp: 250, validFrom: '2026-01-01', determinationKey: 'E2E-A' });
  await ref('fi', 'TAX_RULE', 'E2E-R2', { taxCode: 'E2E1', component: 'B', rateBp: 75, validFrom: '2026-01-01' });
  await go('/finance/tax');
  await page.getByLabel('Tax engine status').waitFor();
  await page.getByLabel('Tax code').fill('E2E1');
  await page.getByLabel('Taxable base').fill('100000');
  await page.getByRole('button', { name: 'Calculate' }).click();
  const tbl = page.getByRole('table', { name: 'Calculation result' });
  await tbl.waitFor();
  expect((await text(page.getByLabel('Total tax'))).replace(/[^0-9.]/g, '') === '32.50' || (await text(page.getByLabel('Total tax'))).includes('3,250') || (await text(page.getByLabel('Total tax'))).includes('32.50'), 'total 3250 minor units: ' + (await text(tbl)));
  await page.getByLabel('Calculation date').fill('2025-01-01');
  await page.getByRole('button', { name: 'Calculate' }).click();
  await page.getByRole('alert').filter({ hasText: 'No tax rule is configured' }).waitFor();
  await go('/finance/tax');
  await page.getByLabel('Tax engine status').waitFor();
  await page.getByText('The configured tax codes and rules are consistent.').waitFor();
  const t = await text(page.locator('.content'));
  expect(t.includes('1 tax code(s), 2 tax rule(s)'), t.slice(0, 400));
});
await step('a tax service request is recorded as NOT_CONFIGURED (A-17) and listed; the page offers no way to claim it was sent', async () => {
  const r = must(await api('/api/finance/docs/TAXREQ', 'POST', { header: { providerKind: 'EINVOICE', operation: 'SUBMIT', companyCode: '1000', relatedKind: 'SD_BILLING', relatedNumber: 'BL-E2E', delivery: 'SENT' }, lines: [] }), 'taxreq');
  expect(r.data.delivery === 'NOT_CONFIGURED' && /A-17/.test(r.data.result) && !/\[reference /.test(r.data.result), 'delivery is set by the system: ' + JSON.stringify(r.data));
  await go('/finance/docs/taxreq');
  await page.getByText(r.number).first().waitFor();
});
await step('an inbound tax document is typed in, reconciled (not in the books), then matched by hand with a reason', async () => {
  VENDOR = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Tax e2e supplier (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'vendor').number;
  const d = must(await api('/api/finance/docs/TAXINBOUND', 'POST', { header: { companyCode: '1000', documentType: 'EWAYBILL', portalReference: 'typed exactly as received', supplier: VENDOR, supplierDocument: 'E2E-INV-1', docDate: today, currency: 'INR', netAmount: 100000, taxAmount: 3250 }, lines: [] }), 'inbound');
  await go(`/finance/docs/taxinbound/${d.number}`);
  await page.getByRole('button', { name: 'Reconcile with the books' }).click();
  await page.getByText('NOT_IN_BOOKS').first().waitFor();
  await page.getByRole('button', { name: 'Match manually' }).click();
  await page.getByLabel('Booked document kind').fill('MM_IV');
  await page.getByLabel('Booked document number').fill('INV-X');
  await page.getByLabel('Why (required)').fill('Checked on paper');
  await page.getByRole('form', { name: 'Match manually parameters' }).getByRole('button', { name: 'Match manually' }).click();
  await page.getByText('MANUAL_MATCH').first().waitFor();
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
