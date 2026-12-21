// Browser end-to-end of materials classification (MM-001), e-catalogue import, shop cart to requisition and punch-out (MM-010); demo data. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node materials.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const DEMO_PW = 'demo-password-123';
const SHOTS = process.env.SHOTS ?? '/tmp/avb_w7/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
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


let BOLT, BOLT2, GLOVE, PEN, VENDOR, CAT;
const ref = (kind, code, fields) => api(`/api/config/reference/mm/${kind}`, 'POST', { code, active: true, fields });
await login('admin', ADMIN_PW);

await step('setup: a two-level class tree with characteristics, classified materials and a vendor (demo data)', async () => {
  must(await ref('MATCLASS', 'E2E_MRO', { name: 'MRO (e2e demo)', scheme: 'E2E', kindOfItem: 'MRO' }), 'class');
  must(await ref('MATCLASS', 'E2E_FAST', { name: 'Fasteners (e2e demo)', scheme: 'E2E', parent: 'E2E_MRO', kindOfItem: 'MRO' }), 'subclass');
  must(await ref('MATCHAR', 'E2E_GRADE', { name: 'Grade', class: 'E2E_MRO', dataType: 'LIST', allowedValues: 'A2,A4', required: true }), 'char grade');
  must(await ref('MATCHAR', 'E2E_LEN', { name: 'Length', class: 'E2E_FAST', dataType: 'NUMBER', unit: 'mm', required: true }), 'char len');
  BOLT = await newMaterial('Bolt (e2e demo)'); BOLT2 = await newMaterial('Long bolt (e2e demo)'); GLOVE = await newMaterial('Glove (e2e demo)'); PEN = 'unused';
  must(await api('/api/mm/docs/MATCLASSIFY', 'POST', { header: { material: BOLT, class: 'E2E_FAST' }, lines: [{ characteristic: 'E2E_GRADE', value: 'A2' }, { characteristic: 'E2E_LEN', value: '40' }] }), 'classify bolt');
  must(await api('/api/mm/docs/MATCLASSIFY', 'POST', { header: { material: BOLT2, class: 'E2E_FAST' }, lines: [{ characteristic: 'E2E_GRADE', value: 'A4' }, { characteristic: 'E2E_LEN', value: '120' }] }), 'classify long bolt');
  const bad = await api('/api/mm/docs/MATCLASSIFY', 'POST', { header: { material: GLOVE, class: 'E2E_FAST' }, lines: [{ characteristic: 'E2E_GRADE', value: 'A9' }] });
  expect(bad.status === 422 && JSON.stringify(bad.body).includes('required') && JSON.stringify(bad.body).includes('not one of'), JSON.stringify(bad.body));
  VENDOR = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'MRO Supplies (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'vendor').number;
});

await step('classification search finds materials by characteristic with numeric comparison and subclasses', async () => {
  await go('/mm/classification-search');
  const form = page.getByRole('form', { name: 'Characteristic search' });
  await form.getByLabel('Class').fill('E2E_MRO');
  await form.getByLabel('Characteristic').fill('E2E_LEN');
  await form.getByLabel('Operator').selectOption('GE');
  await form.getByLabel('Value').fill('50');
  await form.getByRole('button', { name: 'Search' }).click();
  const t = page.getByRole('table', { name: 'Classified materials' });
  await t.locator('tr', { hasText: BOLT2 }).waitFor();
  const body = await text(t);
  expect(body.includes('E2E_LEN = 120') && !body.includes(BOLT + ' '), body);
  await page.screenshot({ path: `${SHOTS}/30-classification-search.png` });
  await form.getByLabel('Operator').selectOption('LT');
  await form.getByRole('button', { name: 'Search' }).click();
  await t.locator('tr', { hasText: BOLT }).first().waitFor();
  expect((await text(t)).includes('E2E_LEN = 40'));
});

await step('catalogue import: a dry run reports every bad row, the good file is saved as a draft and activated', async () => {
  await go('/mm/catalogue-import');
  const form = page.getByRole('form', { name: 'Catalogue import' });
  await form.getByLabel('Vendor *').fill(VENDOR);
  await form.getByLabel('Name *').fill('MRO 2026 (e2e demo)');
  await form.getByLabel('Catalogue CSV').fill(`sku,description,uom,unitPrice,material,leadTimeDays\nG-1,Work glove pair,EA,12.50,${GLOVE},3\nG-1,Duplicate,EA,1,,\nP-9,Pen,XX,abc,,`);
  await form.getByRole('button', { name: 'Check (dry run)' }).click();
  const res = page.getByLabel('Import result');
  await res.waitFor();
  const t = await text(res);
  expect(t.includes('appears twice') && t.includes('unit XX') && t.includes('not an amount'), t);
  await form.getByLabel('Catalogue CSV').fill(`sku,description,uom,unitPrice,material,leadTimeDays\nG-1,Work glove pair,EA,12.50,${GLOVE},3\nP-9,Pen without material,EA,5,,`);
  await form.getByRole('button', { name: 'Import', exact: true }).click();
  await res.getByRole('link').first().waitFor();
  CAT = (await text(res.getByRole('link').first())).trim();
  expect(/^CAT-/.test(CAT), CAT);
  expect((await text(res)).includes('1 not mapped'), await text(res));
  await go(`/mm/catalog/${CAT}`);
  await page.getByRole('button', { name: 'Activate' }).click();
  await page.locator('.page-header .badge', { hasText: 'ACTIVE' }).first().waitFor();
});

await step('shop: search, add to cart, and the cart becomes a draft purchase requisition at the catalogue price', async () => {
  await go('/mm/shop');
  await page.getByLabel('Catalogue search').fill('glove');
  const items = page.getByRole('table', { name: 'Catalogue items' });
  await items.locator('tr', { hasText: 'G-1' }).waitFor();
  await page.getByRole('button', { name: 'Add G-1' }).click();
  await page.getByLabel('Quantity G-1').fill('20');
  expect((await text(page.getByRole('table', { name: 'Cart' }))).includes('250'), await text(page.getByRole('table', { name: 'Cart' })));
  const form = page.getByRole('form', { name: 'Create requisition from cart' });
  await form.getByLabel('Plant').fill('1010');
  await page.screenshot({ path: `${SHOTS}/31-shop.png` });
  await form.getByRole('button', { name: 'Create purchase requisition' }).click();
  await page.getByRole('heading', { name: /Purchase requisition PRQ-/ }).waitFor();
  const body = await text(page.locator('main'));
  expect(body.includes('DRAFT') && body.includes(CAT) && body.includes(GLOVE), body.slice(0, 400));
});

await step('an item without a material cannot be put in a cart', async () => {
  await go('/mm/shop');
  await page.getByLabel('Catalogue search').fill('pen');
  const items = page.getByRole('table', { name: 'Catalogue items' });
  await items.locator('tr', { hasText: 'P-9' }).waitFor();
  expect((await text(items)).includes('not mapped to a material'));
  expect(await page.getByRole('button', { name: 'Add P-9' }).count() === 0);
  const r = await api('/api/mm/catalogue/cart/requisition', 'POST', { companyCode: '1000', plant: '1010', items: [{ catalogue: CAT, sku: 'P-9', qty: 1 }] });
  expect(r.status === 422 && JSON.stringify(r.body).includes('not mapped'), JSON.stringify(r.body));
});

await step('punch-out through the stub: start a session, return a cart, get a requisition and the session is closed', async () => {
  must(await ref('PUNCHOUT_VENDOR', 'E2E_SHOP', { name: 'MRO shop (e2e demo)', vendor: VENDOR, endpoint: 'https://shop.invalid/punchout', buyerIdentity: 'e2e' }), 'setup');
  await go('/mm/punchout-start');
  const form = page.getByRole('form', { name: 'Start punch-out' });
  await form.getByLabel('Punch-out setup (code) *').fill('E2E_SHOP');
  await form.getByLabel('Plant *').fill('1010');
  await form.getByRole('button', { name: 'Start' }).click();
  await page.getByText('stub://punchout/').waitFor();
  await page.getByLabel('Returned cart').fill('G-1;4;1100;INR');
  await page.getByRole('button', { name: 'Create requisition' }).click();
  await page.getByRole('heading', { name: /Purchase requisition PRQ-/ }).waitFor();
  const pr = await text(page.locator('main'));
  expect(/11\.00|1,100|1100/.test(pr) && pr.includes(GLOVE), pr.slice(0, 500));
  await go('/mm/punchout');
  await page.getByText('RETURNED').first().waitFor();
});


let SCO;
await step('subcontracting: release creates the service order; issue components, receive the sub-assembly, reconcile, stock at vendor', async () => {
  const C1 = await newMaterial('Casting (e2e demo)'), FG = await newMaterial('Machined housing (e2e demo)');
  must(await api('/api/mm/docs/MATPLANT', 'POST', { header: { material: C1, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'RM' }, lines: [] }), 'setup c1');
  must(await api('/api/mm/docs/MATPLANT', 'POST', { header: { material: FG, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'FG' }, lines: [] }), 'setup fg');
  const d = must(await api('/api/mm/docs/MOVE', 'POST', { header: { movementType: 'INITIAL_STOCK', companyCode: '1000', plant: '1010', storageLocation: '0001', docDate: new Date().toISOString().slice(0, 10), currency: 'INR' }, lines: [{ material: C1, qty: 50, unitPrice: 1000 }] }), 'initial');
  must(await api(`/api/mm/docs/MOVE/${d.number}/actions/post`, 'POST', { params: {} }), 'post');
  SCO = must(await api('/api/mm/docs/SUBCON', 'POST', { header: { companyCode: '1000', plant: '1010', vendor: VENDOR, docDate: new Date().toISOString().slice(0, 10), currency: 'INR', material: FG, qty: 10, uom: 'EA', servicePrice: 200 }, lines: [{ material: C1, qtyPerUnit: 2 }] }), 'subcon').number;
  await go(`/mm/subcon/${SCO}`);
  await page.getByRole('button', { name: /Release and create the service purchase order/ }).click();
  await page.getByRole('form', { name: 'Issue components' }).waitFor();
  const poNo = must(await api(`/api/mm/docs/SUBCON/${SCO}`), 'get').data.po;
  const tok = await page.evaluate(async (pw) => { const r = await fetch('/api/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: 'approver', password: pw }) }); return (await r.json()).token; }, DEMO_PW);
  const as = async (path, method = 'GET', body) => page.evaluate(async ([p, m, b, t]) => { const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined }); return { status: r.status, body: await r.json().catch(() => null) }; }, [path, method, body, tok]);
  const inbox = must(await as('/api/workflow/inbox'), 'inbox');
  const req = inbox.find((r) => JSON.stringify(r).includes(poNo));
  expect(!!req, JSON.stringify(inbox).slice(0, 400));
  must(await as(`/api/workflow/requests/${req.number ?? req.id}/approve`, 'POST', { comment: 'ok' }), 'approve');
  await go(`/mm/subcon/${SCO}`);
  await page.getByLabel(`Issue ${C1}`).fill('20');
  await page.getByRole('button', { name: 'Issue to the job-worker' }).click();
  await page.getByRole('table', { name: 'Reconciliation' }).locator('tr', { hasText: C1 }).getByText('20', { exact: true }).first().waitFor();
  const t1 = await text(page.getByRole('table', { name: 'Reconciliation' }));
  expect(/20\s+0\s+0\s+0/.test(t1), t1);
  await page.getByLabel('Quantity received').waitFor();
  await page.getByLabel('Quantity received').fill('5');
  await page.getByRole('button', { name: 'Receive and consume components' }).click();
  await page.getByText('Received; components consumed').waitFor();
  await page.getByRole('table', { name: 'Reconciliation' }).locator('tr', { hasText: C1 }).getByText('10', { exact: true }).first().waitFor();
  const t2 = await text(page.getByRole('table', { name: 'Reconciliation' }));
  expect(/20\s+10\s+10\s+0/.test(t2), t2);
  await page.screenshot({ path: `${SHOTS}/32-subcontract.png` });
  await go('/mm/stock-at-vendor');
  const sv = await text(page.getByRole('table', { name: 'Stock at vendor' }));
  expect(sv.includes(SCO) && sv.includes(C1) && sv.includes('10'), sv);
  // a plain goods receipt on the service order is refused
  const so = must(await api(`/api/mm/docs/SUBCON/${SCO}`), 'get');
  const gr = await api('/api/mm/docs/GR', 'POST', { header: { companyCode: '1000', plant: '1010', storageLocation: '0001', po: so.data.po, docDate: new Date().toISOString().slice(0, 10) }, lines: [{ poLine: 1, qty: 1 }] });
  expect(gr.status === 422 && JSON.stringify(gr.body).includes('subcontracting'), JSON.stringify(gr.body));
});

await step('vendor evaluation page renders from the sourcing scorecards', async () => {
  await go('/mm/vendor-ranking');
  await page.getByRole('heading', { name: 'Vendor evaluation' }).waitFor();
  await page.getByText('No scorecards yet').waitFor();
});

await step('shipment file: configured checks, landed cost allocation, supplier risk and forecast screens', async () => {
  const must2 = must;
  must2(await ref('TRADE_DOC', 'BOL', { name: 'Bill of lading' }), 'ref doc');
  must2(await ref('TRADE_CHECK', 'E2E1', { name: 'Bill of lading present', kind: 'REQUIRED_DOCUMENT', parameter: 'BOL', severity: 'BLOCK' }), 'ref check');
  const mat = await newMaterial('Imported part (e2e demo)');
  const v = must2(await api('/api/mm/docs/IMPSHIP', 'POST', { header: { companyCode: '1000', direction: 'IMPORT', vendor: VENDOR, docDate: new Date().toISOString().slice(0, 10), currency: 'INR', countryOfOrigin: 'DE' }, lines: [{ material: mat, qty: 10, uom: 'EA', goodsValue: 100000 }] }), 'shipment');
  const n = v.number;
  const bad = await api(`/api/mm/docs/IMPSHIP/${n}/actions/clear`, 'POST', { params: {} });
  expect(bad.status === 422 && JSON.stringify(bad.body).includes('missing'), `${bad.status} ${JSON.stringify(bad.body)}`);
  must2(await api(`/api/mm/docs/IMPSHIP/${n}/actions/document`, 'POST', { params: { type: 'BOL', reference: 'B-1' } }), 'document');
  const lc = must2(await api('/api/mm/docs/LANDEDCOST', 'POST', { header: { shipment: n, docDate: new Date().toISOString().slice(0, 10), currency: 'INR', basis: 'VALUE' }, lines: [{ costType: 'freight', amount: 5000 }] }), 'landed');
  must2(await api(`/api/mm/docs/LANDEDCOST/${lc.number}/actions/post`, 'POST', { params: {} }), 'post');
  await go(`/mm/impship/${n}`);
  await page.getByRole('table', { name: 'Compliance checks' }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Compliance checks' }))).includes('PASS'), 'check passes after the document is recorded');
  const lt = await text(page.getByRole('table', { name: 'Landed cost' }));
  expect(lt.includes('1,050.00') || lt.includes('1050'), lt);
  await page.screenshot({ path: `${SHOTS}/33-shipment.png` });
  await go('/mm/supplier-risk');
  await page.getByRole('heading', { name: 'Supplier risk' }).waitFor();
  await go('/mm/forecast');
  await page.getByRole('heading', { name: 'Demand forecast' }).waitFor();
  await page.getByRole('textbox', { name: 'Material' }).fill(mat); await page.getByRole('textbox', { name: 'Plant' }).fill('1010');
  await page.getByRole('button', { name: 'Forecast' }).click();
  await page.getByText('There is no issue history').waitFor();
});

await step('an unknown search operator is refused by the API with 422', async () => {
  const r = await api('/api/mm/classification/search?op=BETWEEN');
  expect(r.status === 422, String(r.status));
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
