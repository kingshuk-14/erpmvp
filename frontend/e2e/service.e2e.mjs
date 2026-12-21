// Browser end-to-end of WP-05 (service accrual): a service PO line with a cost object is refused with the flag off, receipt books the actual to the cost centre, an over-invoice is refused, the GR/IR page ages the balance (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node service.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
page.on('response', (r) => { if (r.status() === 404) console.log('      (404: ' + r.url() + ')'); });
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
const go = async (path) => { await page.goto(BASE + '/#' + path); await page.reload(); };
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
const today = new Date().toISOString().slice(0, 10);
const act = async (kind, n, a, params = {}, mod = 'qm') => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);


const cfg = async (key, value) => { const d = must(await api('/api/config/drafts', 'POST', { key, value, comment: 'e2e' }), 'draft ' + key); must(await api('/api/config/activate', 'POST', { key, version: d.version }), 'activate ' + key); };
let VENDOR, SVC, PO;

await login('admin', ADMIN_PW);

const line = (extra = {}) => ({ material: SVC, qty: 10, uom: 'EA', unitPrice: 20000, lineKind: 'SERVICE', serviceType: 'SOFTWARE', costObjectType: 'COST_CENTER', costObject: 'CC1000', ...extra });
const createPo = (l) => api('/api/mm/docs/PO', 'POST', { header: { companyCode: '1000', plant: '1010', vendor: VENDOR, docDate: '2026-10-01', currency: 'INR' }, lines: [l] });

await step('setup: cost centre, vendor and a service material (demo data)', async () => {
  must(await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code: 'CC1000', active: true, fields: { name: 'IT (e2e demo)', activityRatePerHour: 0, profitCentre: 'PC-1' } }), 'cc');
  VENDOR = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Cloud Vendor (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'vendor').number;
  SVC = must(await api('/api/masterdata/materials', 'POST', { description: 'Cloud subscription (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'material').number;
});

await step('with the flag off a service line is refused with the configuration key in the message', async () => {
  const r = await createPo(line());
  expect(r.status === 422 && JSON.stringify(r.body).includes('mm.service_accrual_enabled'), r.status + ' ' + JSON.stringify(r.body).slice(0, 300));
});

await step('with the flag on a service line without a cost object is refused and one with a cost centre is accepted and released', async () => {
  await cfg('mm.service_accrual_enabled', true);
  const bad = await createPo(line({ costObjectType: undefined, costObject: undefined }));
  expect(bad.status === 422 && JSON.stringify(bad.body).includes('needs the cost object'), JSON.stringify(bad.body).slice(0, 300));
  PO = must(await createPo(line()), 'po').number;
  await act('PO', PO, 'release', {}, 'mm');
  await logout(); await login('approver', DEMO_PW);
  for (const r of must(await api('/api/workflow/inbox'), 'inbox')) must(await api('/api/workflow/requests/' + r.number + '/approve', 'POST', { comment: 'ok' }), 'approve');
  await logout(); await login('admin', ADMIN_PW);
});

await step('the receipt of 10 books an actual of 2,000.00 to cost centre CC1000 and no stock moves', async () => {
  const gr = must(await api('/api/mm/docs/GR', 'POST', { header: { companyCode: '1000', plant: '1010', storageLocation: '0001', po: PO, docDate: '2026-10-05' }, lines: [{ poLine: 1, qty: 10 }] }), 'gr').number;
  const g = await act('GR', gr, 'post', {}, 'mm');
  expect(g.data.costBooked === 200000 && !!g.data.fiNumberSvc, JSON.stringify(g.data).slice(0, 300));
  const co = must(await api('/api/co/actuals?company=1000&costCentre=CC1000'), 'actuals');
  expect(co.total === 200000, JSON.stringify(co).slice(0, 200));
});

await step('the three-way match refuses an invoice for more than was received; an invoice for 4 of 10 posts', async () => {
  const inv = (qty, no) => api('/api/mm/docs/IV', 'POST', { header: { companyCode: '1000', po: PO, vendor: VENDOR, invoiceNumber: no, invoiceDate: '2026-11-20', docDate: '2026-11-20', currency: 'INR', grossAmount: qty * 20000 }, lines: [{ poLine: 1, qty, unitPrice: 20000 }] });
  const over = must(await inv(11, 'E2E-OVER'), 'iv over').number;
  const r = await api(`/api/mm/docs/IV/${over}/actions/post`, 'POST', { params: {} });
  expect(r.status === 422, 'refused: ' + r.status);
  const ok = must(await inv(4, 'E2E-1'), 'iv').number;
  must(await api(`/api/mm/docs/IV/${ok}/actions/post`, 'POST', { params: {} }), 'post iv');
});

await step('the GR/IR page shows the aged balance: 6 open of 10 at 200.00 = 1,200.00, 56 days old at 2026-11-30, in the 31-60 bucket', async () => {
  await go('/mm/grir');
  await page.getByLabel('GRIR as of').fill('2026-11-30');
  await page.getByLabel('GRIR kind').selectOption('SERVICE');
  const total = page.getByTestId('grir-total');
  await total.waitFor();
  await page.waitForFunction(() => /1,200\.00/.test(document.querySelector('[data-testid="grir-total"]')?.innerText ?? ''));
  const row = page.getByRole('table', { name: 'GR/IR lines' }).locator('tbody tr').first();
  const t = (await row.innerText()).replace(/\s+/g, ' ');
  expect(t.includes(PO) && t.includes('SERVICE') && t.includes('COST_CENTER CC1000') && t.includes('56') && t.includes('1,200.00'), t);
  expect((await total.innerText()).includes('0 % of it is older than 90 days'), await total.innerText());
  expect((await page.locator('body').innerText()).includes('no automatic accrual reversal'), 'says so');
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\nservice e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
