// Browser end-to-end of the sourcing close-out: equipment of a supplier from Plant Maintenance in the supplier 360 (SRC-004), shortlist with the points behind each score (SRC-006),
// scheduling agreement released as a purchase order (SRC-009), award hand-off to purchasing price conditions and vendor purchasing data (SRC-013). Demo data. Restart the harness first:
//   BASE=http://127.0.0.1:19400 PLAYWRIGHT_MODULE=/opt/npm-tools/node_modules/playwright PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers node srcclose.e2e.mjs
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1360, height: 1000 } });
const page = await ctx.newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[01349]|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-srcclose-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { expect(r.status >= 200 && r.status < 300, `${what}: HTTP ${r.status} ${JSON.stringify(r.body)?.slice(0, 300)}`); return r.body; };
const create = async (mod, kind, header, lines = []) => must(await api(`/api/${mod}/docs/${kind}`, 'POST', { header, lines }), `create ${kind}`);
const act = async (mod, kind, no, action, params = {}) => must(await api(`/api/${mod}/docs/${kind}/${no}/actions/${action}`, 'POST', { params }), `${kind} ${action}`);
const iso = (d) => d.toISOString().slice(0, 10);
const inDays = (n) => iso(new Date(Date.now() + n * 86400000));
const MAT = 'MAT00000001';
const DEMO_PW = 'demo-password-123';
async function login(u, p) {
  await page.evaluate(() => sessionStorage.clear());
  await page.goto(BASE + '/#/login'); await page.reload();
  await page.getByLabel('Username').fill(u); await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();
}
/** The approver decides every open approval request; the admin signs in again afterwards. */
async function approveAll() {
  await login('approver', DEMO_PW);
  const inbox = must(await api('/api/workflow/inbox'), 'inbox');
  for (const r of inbox) must(await api('/api/workflow/requests/' + r.number + '/approve', 'POST', { comment: 'ok' }), 'approve');
  await login('admin', ADMIN_PW);
}
let V, V2, EQ, SA, PO, RFQ, PCN;

await page.goto(BASE + '/#/login');
await page.getByLabel('Username').fill('admin');
await page.getByLabel('Password').fill(ADMIN_PW);
await page.getByRole('button', { name: 'Sign in' }).click();
await page.getByTestId('whoami').waitFor();

await step('setup: two vendors, a material setup, a pump supplied by the first vendor with one breakdown', async () => {
  V = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Pump Maker (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'vendor').number;
  V2 = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Steel Maker (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'vendor 2').number;
  must(await api('/api/mm/docs/MATPLANT', 'POST', { header: { material: MAT, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'RM' }, lines: [] }), 'matplant');
  must(await api('/api/config/reference/src/CATEGORY', 'POST', { code: 'STEEL', active: true, fields: { name: 'Steel (e2e demo)', materials: MAT } }), 'category');
  EQ = (await create('pm', 'EQUIPMENT', { name: 'Cooling pump (e2e demo)', companyCode: '1000', plant: '1010', costCentre: 'CC1000', supplier: V })).number;
  await create('pm', 'NOTIFICATION', { equipment: EQ, type: 'BREAKDOWN', description: 'Seized (e2e demo)', priority: 'URGENT', reportedBy: 'operator' });
});

await step('supplier 360 lists the equipment of the supplier with its breakdowns from Plant Maintenance', async () => {
  await go('/src/supplier360?vendor=' + V);
  await page.getByRole('button', { name: 'Show' }).click();
  const t = page.getByRole('table', { name: 'Equipment of the supplier' });
  await t.waitFor();
  const s = await text(t);
  expect(s.includes(EQ) && s.includes('Cooling pump'), 'equipment row: ' + s);
  expect(/Breakdowns\s*Open notifications\s*Last breakdown\s*.*1\s+1/.test(s) || s.includes(' 1 1 '), 'one breakdown and one open notification: ' + s);
});

await step('shortlist screen ranks suppliers and shows the points of every factor', async () => {
  must(await api('/api/src/docs/SUPPROFILE', 'POST', { header: { vendor: V2, country: 'IN', category: 'STEEL' }, lines: [] }), 'profile');
  const p2 = must(await api('/api/src/docs/SUPPROFILE', 'POST', { header: { vendor: V, country: 'IN', category: 'STEEL', complianceFlag: true }, lines: [] }), 'profile 2');
  expect(p2.number, 'profile');
  await go('/src/shortlist');
  await page.getByLabel('Shortlist category').fill('STEEL');
  await page.getByRole('button', { name: 'Shortlist suppliers' }).click();
  const t = page.getByRole('table', { name: 'Factors of ' + V });
  await t.waitFor();
  const flagged = await text(t);
  expect(flagged.includes('compliance') && flagged.includes('-25'), 'the compliance concern costs 25 points and says why: ' + flagged);
  const other = await text(page.getByRole('table', { name: 'Factors of ' + V2 }));
  expect(other.includes('category') && other.includes('+15') === false && other.includes('15'), 'category match gives 15: ' + other);
  const heads = await page.locator('.tile-dense h4').allInnerTexts();
  expect(heads[0].includes(V2) && heads[1].includes(V), 'the clean supplier ranks first: ' + heads.join(' / '));
});

await step('benchmark shows what was awarded before', async () => {
  await go('/src/shortlist');
  await page.getByLabel('Benchmark material').fill(MAT);
  await page.getByRole('button', { name: 'Benchmark', exact: true }).click();
  const r = page.getByLabel('Benchmark result');
  await r.waitFor();
  expect((await text(r)).includes('awarded prices'), 'awarded prices are part of the answer');
});

await step('scheduling agreement: schedule two deliveries, release the due one as a purchase order', async () => {
  SA = (await create('src', 'CONTRACT', { companyCode: '1000', vendor: V2, currency: 'INR', docDate: inDays(0), validFrom: inDays(-5), validTo: inDays(400), kind: 'SCHEDULING_AGREEMENT' }, [{ material: MAT, uom: 'KG', price: 4800, maxQty: 100 }])).number;
  await act('src', 'CONTRACT', SA, 'activate');
  await approveAll();
  await act('src', 'CONTRACT', SA, 'schedule', { material: MAT, deliveryDate: inDays(10), qty: 40 });
  await act('src', 'CONTRACT', SA, 'schedule', { material: MAT, deliveryDate: inDays(200), qty: 40 });
  await go('/src/contract/' + SA);
  const t = page.getByRole('table', { name: 'Delivery schedule' });
  await t.waitFor();
  expect((await text(t)).includes('OPEN'), 'open lines shown');
  await page.getByLabel('Release plant').fill('1010');
  await page.getByLabel('Release up to').fill(inDays(30));
  await page.getByRole('button', { name: /Release due deliveries/ }).click();
  await page.waitForURL(/\/mm\/po\/PO/);
  PO = page.url().split('/').pop();
  await page.getByRole('heading', { name: new RegExp(PO) }).waitFor();
  const body = await text(page.locator('.content'));
  expect(body.includes('4,800') || body.includes('48.00') || body.includes('4800'), 'priced from the agreement: ' + body.slice(0, 300));
  await go('/src/contract/' + SA);
  const after = await text(page.getByRole('table', { name: 'Delivery schedule' }));
  expect(after.includes('RELEASED') && after.includes(PO) && after.includes('OPEN'), 'one released with its order, one still open: ' + after);
});

await step('award hand-off: price condition and vendor purchasing data from the award, once', async () => {
  RFQ = (await create('src', 'RFQ', { companyCode: '1000', plant: '1010', title: 'Steel (e2e demo)', currency: 'INR', docDate: inDays(0), deadline: inDays(10) }, [{ material: MAT, qty: 100, uom: 'KG' }])).number;
  await act('src', 'RFQ', RFQ, 'invite', { vendor: V2 });
  await act('src', 'RFQ', RFQ, 'publish');
  const bid = await create('src', 'BID', { rfq: RFQ, companyCode: '1000', vendor: V2, docDate: inDays(0), currency: 'INR', validUntil: inDays(60), leadTimeDays: 14, paymentTerms: 'Net 45' }, [{ rfqLine: 1, unitPrice: 4700 }]);
  await act('src', 'BID', bid.number, 'submit');
  await act('src', 'RFQ', RFQ, 'close');
  await act('src', 'RFQ', RFQ, 'award', { bid: bid.number, contractValidTo: inDays(300), justification: 'single bid (e2e demo)' });
  await approveAll();
  await go('/src/rfq/' + RFQ);
  await page.getByRole('button', { name: /Hand over price conditions/ }).click();
  const st = page.getByRole('status').filter({ hasText: 'Created' });
  await st.waitFor();
  PCN = (await text(st)).match(/PCN-\d+/)[0];
  await page.getByRole('button', { name: /Hand over price conditions/ }).click();
  await page.getByRole('status').filter({ hasText: 'Already handed over' }).waitFor();
  await go('/mm/pricecond/' + PCN);
  await page.getByText('AWARD').first().waitFor();
  const body = await text(page.locator('.content'));
  expect(body.includes('AWARD') && (body.includes('4,700') || body.includes('47.00') || body.includes('4700')), 'the condition carries the awarded price and its source: ' + body.slice(0, 400));
  const vd = must(await api('/api/mm/docs/VENDORPURCH'), 'vendor data');
  const row = vd.find((d) => d.data.vendor === V2);
  expect(row && row.data.paymentTerms === 'Net 45' && Number(row.data.leadTimeDays) === 14, 'vendor purchasing data holds the agreed terms: ' + JSON.stringify(row?.data));
});

await step('no browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`srcclose e2e: ${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
