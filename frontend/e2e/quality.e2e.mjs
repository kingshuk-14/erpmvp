// Browser end-to-end of quality depth: incoming inspection at goods receipt, certificates, SPC, supplier quality and audit export (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node quality.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
const today = new Date().toISOString().slice(0, 10);
const act = async (kind, n, a, params = {}, mod = 'qm') => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);

let PO1, PO2, VENDOR, PART, GR1, LOT1, GR2, LOT2, CERT, PARAM, PARAM2;

const releasePo = async (qty) => {
  const po = must(await api('/api/mm/docs/PO', 'POST', { header: { companyCode: '1000', plant: '1010', vendor: VENDOR, docDate: today, currency: 'INR' }, lines: [{ material: PART, qty, uom: 'EA', unitPrice: 1000 }] }), 'po');
  await act('PO', po.number, 'release', {}, 'mm');
  return po.number;
};
const receive = async (po, qty) => {
  const gr = must(await api('/api/mm/docs/GR', 'POST', { header: { companyCode: '1000', plant: '1010', storageLocation: '0001', po, docDate: today }, lines: [{ poLine: 1, qty }] }), 'gr');
  await act('GR', gr.number, 'post', {}, 'mm');
  return gr.number;
};

await login('admin', ADMIN_PW);

await step('setup: vendor, material with valuation, goods-receipt inspection plan, incoming inspection switched on (demo data)', async () => {
  VENDOR = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Quality Supplier (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'vendor').number;
  PART = must(await api('/api/masterdata/materials', 'POST', { description: 'Shaft (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), 'material').number;
  must(await api('/api/mm/docs/MATPLANT', 'POST', { header: { material: PART, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'RM' }, lines: [] }), 'setup');
  const plan = must(await api('/api/qm/docs/INSPPLAN', 'POST', { header: { material: PART, plant: '1010', origin: 'GOODS_RECEIPT', sampleType: 'ALL', standard: 'SPEC-77 rev B (e2e demo)' }, lines: [{ characteristic: 'Diameter', type: 'QUANTITATIVE', lower: 9, upper: 11, unit: 'mm' }, { characteristic: 'Surface', type: 'QUALITATIVE' }] }), 'plan');
  await act('INSPPLAN', plan.number, 'activate');
  const d = must(await api('/api/config/drafts', 'POST', { key: 'mm.gr.inspect_when_plan', value: true, comment: 'e2e' }), 'draft');
  must(await api('/api/config/activate', 'POST', { key: 'mm.gr.inspect_when_plan', version: d.version }), 'activate');
  PO1 = await releasePo(100); PO2 = await releasePo(100);
  await logout(); await login('approver', DEMO_PW);
  for (const r of must(await api('/api/workflow/inbox'), 'inbox')) must(await api('/api/workflow/requests/' + r.number + '/approve', 'POST', { comment: 'ok' }), 'approve');
  await logout(); await login('admin', ADMIN_PW);
});

const lotOf = async (gr) => Object.assign({}, (must(await api(`/api/mm/docs/GR/${gr}`), 'gr').data.lines)[0]).qmLot;
const measure = async (lot, v, surface = 'PASS') => { await act('INSPLOT', lot, 'record', { line: 1, value: v }); await act('INSPLOT', lot, 'record', { line: 2, verdict: surface }); };
const stockRow = async (sloc) => { const rows = must(await api(`/api/mm/stock?material=${PART}&plant=1010`), 'stock'); return (rows.find((r) => r.storageLocation === sloc) ?? { qtyMilli: 0 }).qtyMilli; };

await step('goods receipt goes to quality stock: the receipt page shows the open inspection lot and the stock sits in QI', async () => {
  GR1 = await receive(PO1, 100);
  LOT1 = await lotOf(GR1);
  expect(LOT1 && LOT1.startsWith('IL-'), 'lot ' + LOT1);
  expect((await stockRow('QI')) === 100000 && (await stockRow('0001')) === 0, 'stock in QI only');
  await go(`/mm/GR/${GR1}`);
  const t = await text(page.getByRole('table', { name: 'Incoming inspection' }));
  expect(t.includes(LOT1) && t.includes('QI') && t.includes('In quality inspection'), t);
  await page.getByRole('link', { name: LOT1 }).click();
  await page.getByRole('heading', { name: new RegExp('Inspection lot ' + LOT1) }).waitFor();
  const lot = must(await api(`/api/qm/docs/INSPLOT/${LOT1}`), 'lot');
  expect(lot.data.supplier === VENDOR, 'the lot names the supplier');
});

await step('the quality stock cannot be issued while in inspection', async () => {
  const d = must(await api('/api/mm/docs/MOVE', 'POST', { header: { movementType: 'ISSUE_COST_OBJECT', companyCode: '1000', plant: '1010', storageLocation: 'QI', docDate: today, currency: 'INR', costObject: 'CC1000' }, lines: [{ material: PART, qty: 1 }] }), 'issue draft');
  const p = await api(`/api/mm/docs/MOVE/${d.number}/actions/post`, 'POST', { params: {} });
  expect(p.status === 422 && JSON.stringify(p.body).includes('quality inspection'), p.status + ' ' + JSON.stringify(p.body));
});

await step('usage decision accept releases the stock to the receiving location and the receipt page says so', async () => {
  await measure(LOT1, 10);
  await act('INSPLOT', LOT1, 'accept');
  expect((await stockRow('QI')) === 0 && (await stockRow('0001')) === 100000, 'released');
  await go(`/mm/GR/${GR1}`);
  const t = await text(page.getByRole('table', { name: 'Incoming inspection' }));
  expect(t.includes('Released') && t.includes('0001'), t);
});

await step('certificates: issue a material test certificate from the accepted lot, verify it in the browser', async () => {
  await go(`/qm/insplot/${LOT1}`);
  await page.getByRole('button', { name: 'Issue material test certificate' }).click();
  await page.getByRole('heading', { name: /Certificate \(CoC \/ MTC\) CE-/ }).waitFor();
  CERT = (await page.getByRole('heading', { name: /CE-/ }).innerText()).match(/CE-\d+/)[0];
  const content = await text(page.getByRole('table', { name: 'Certified characteristics' }));
  expect(content.includes('Diameter') && content.includes('10'), content);
  const seal = (await text(page.getByTestId('seal'))).trim();
  expect(/^[0-9a-f]{64}$/.test(seal), 'seal ' + seal);
  await page.getByRole('button', { name: 'Verify certificate' }).click();
  await page.getByTestId('verdict').getByText('VALID', { exact: true }).waitFor();
  await page.getByLabel('Presented seal').fill('deadbeef');
  await page.getByRole('button', { name: 'Verify certificate' }).click();
  await page.getByTestId('verdict').getByText('NOT VALID').waitFor();
});

await step('a revoked certificate no longer verifies', async () => {
  await act('CERT', CERT, 'revoke', { reason: 'Lot recalled (e2e demo)' });
  await go(`/qm/cert/${CERT}`);
  await page.getByRole('button', { name: 'Verify certificate' }).click();
  await page.getByTestId('verdict').getByText('NOT VALID').waitFor();
  expect((await text(page.getByRole('table', { name: 'Verification checks' }))).includes('NOT_REVOKED'));
});

await step('a rejected receipt blocks its stock; supplier quality shows the supplier with its non-conformance', async () => {
  GR2 = await receive(PO2, 100);
  LOT2 = await lotOf(GR2);
  await measure(LOT2, 14);
  await act('INSPLOT', LOT2, 'reject', { comment: 'Out of tolerance (e2e demo)' });
  expect((await stockRow('BL')) === 100000 && (await stockRow('0001')) === 100000, 'blocked');
  await go(`/qm/insplot/${LOT2}`);
  await page.getByRole('button', { name: 'Raise non-conformance report' }).click();
  await page.getByRole('heading', { name: /Non-conformance report NC-/ }).waitFor();
  await go('/qm/supplier-quality');
  const row = await text(page.getByRole('table', { name: 'Supplier quality' }).locator('tr', { hasText: VENDOR }));
  expect(row.includes(VENDOR) && row.includes('500000') && row.includes('0 / 1 / 0'), row);
});

await step('SPC: a parameter with readings shows X-bar and R charts, capability and a rule signal', async () => {
  PARAM = must(await api('/api/qm/docs/SPCPARAM', 'POST', { header: { name: 'Bore diameter (e2e demo)', unit: 'mm', subgroupSize: 2, lsl: 9, usl: 11, baseline: 5 }, lines: [] }), 'param').number;
  const sets = [[10.0, 10.2], [9.9, 10.1], [10.1, 10.3], [10.0, 10.0], [10.0, 10.2], [10.9, 11.1]];
  for (const s of sets) must(await api('/api/qm/docs/SPCSAMPLE', 'POST', { header: { parameter: PARAM, takenOn: today }, lines: s.map((value) => ({ value })) }), 'sample');
  await go('/qm/spc');
  const ov = await text(page.getByRole('table', { name: 'SPC parameters overview' }));
  expect(ov.includes(PARAM) && ov.includes('SIGNALS'), ov);
  await page.getByRole('link', { name: PARAM }).click();
  await page.getByRole('img', { name: 'X-bar chart', exact: true }).waitFor();
  await page.getByRole('img', { name: 'R chart', exact: true }).waitFor();
  const cap = await text(page.getByRole('table', { name: 'Capability' }));
  expect(cap.includes('Cpk') && /Cp [0-9]/.test(cap), cap);
  const sig = await text(page.getByRole('table', { name: 'Signals' }));
  expect(sig.includes('XBAR') && sig.includes('3-sigma'), sig);
  expect((await page.locator('circle[data-flag="true"]').count()) >= 1, 'a flagged point');
  await page.screenshot({ path: `${SHOTS}/qm-spc.png`, fullPage: true });
});

await step('SPC: a subgroup with the wrong number of readings is refused', async () => {
  const r = await api('/api/qm/docs/SPCSAMPLE', 'POST', { header: { parameter: PARAM }, lines: [{ value: 10 }] });
  expect(r.status === 422 && JSON.stringify(r.body).includes('subgroups of 2'), r.status + JSON.stringify(r.body));
});

await step('audit export: the strict demo profile exports events, runs checks and seals the list with a digest', async () => {
  await go('/qm/audit-export');
  await page.getByLabel('Profile').selectOption('DEMO-STRICT');
  await page.getByRole('button', { name: 'Prepare export' }).click();
  const digest = (await text(page.getByTestId('digest'))).trim();
  expect(/^[0-9a-f]{64}$/.test(digest), 'digest ' + digest);
  const checks = await text(page.getByRole('table', { name: 'Checks' }));
  expect(checks.includes('Every usage decision') && checks.includes('certificate verifies'), checks);
  const ev = await text(page.getByRole('table', { name: 'Events' }));
  expect(ev.includes('INSPLOT_CREATED') && ev.includes('INSPLOT_ACCEPT') && ev.includes('CERT_CREATED'), 'events: ' + ev.length + ' ' + ev.slice(-300));
  await page.getByRole('button', { name: 'Download CSV' }).waitFor();
  await page.screenshot({ path: `${SHOTS}/qm-audit-export.png`, fullPage: true });
});

await step('warranty claims: coverage is computed, similar defects form a cluster in the UI, an out-of-warranty claim needs goodwill', async () => {
  const mk = async (text, deliveredOn, claimedOn, extra = {}) => must(await api('/api/qm/docs/WARRANTY', 'POST', { header: { material: PART, deliveredOn, claimedOn, description: text, ...extra }, lines: [] }), 'claim');
  const a = await mk('Bearing noise and overheating after two weeks', '2026-01-15', '2026-09-01');
  await mk('Overheated bearing, noisy operation', '2026-02-15', '2026-09-10');
  await mk('Bearing overheating and noise', '2026-03-15', '2026-10-05');
  await mk('Seal leaking at the flange', '2026-01-15', '2026-10-06');
  expect(a.data.coverage === 'IN_WARRANTY' && a.data.coverageEnd === '2027-01-15', 'coverage ' + JSON.stringify(a.data));
  const old = await mk('Housing crack', '2024-01-15', '2026-10-06');
  expect(old.data.coverage === 'OUT_OF_WARRANTY', 'out of warranty');
  const refused = await api(`/api/qm/docs/WARRANTY/${old.number}/actions/accept`, 'POST', { params: {} });
  expect(refused.status === 422, 'goodwill needed: ' + refused.status);
  await act('WARRANTY', old.number, 'accept', { goodwill: 'YES' });
  await go('/qm/warranty-clusters');
  await page.getByRole('heading', { name: 'Defect clusters' }).waitFor();
  await page.getByRole('status').filter({ hasText: /5 claim\(s\) analysed by provider STUB: 1 cluster\(s\), 2 claim\(s\) not in a cluster/ }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Clusters' }));
  expect(t.includes('bear') && t.includes(a.number), 'cluster table ' + t);
  await page.screenshot({ path: `${SHOTS}/qm-warranty-clusters.png`, fullPage: true });
});

await step('warranty claims: a root cause is suggested from the similar claims that already have one', async () => {
  const claims = must(await api('/api/qm/docs/WARRANTY'), 'claims');
  const bearing = claims.filter((c) => /bearing/i.test(c.data.description)).sort((x, y) => x.number.localeCompare(y.number));
  expect(bearing.length === 3, 'three bearing claims: ' + bearing.length);
  await act('WARRANTY', bearing[0].number, 'accept', { rootCause: 'Bearing under-lubricated (e2e demo)' });
  await act('WARRANTY', bearing[1].number, 'accept', { rootCause: 'Bearing under-lubricated (e2e demo)' });
  await go('/qm/WARRANTY/' + bearing[2].number);
  const t = await text(page.getByRole('table', { name: 'Root-cause suggestions' }));
  expect(t.includes('Bearing under-lubricated (e2e demo)') && t.includes(bearing[0].number), t);
});

await step('vision checkpoint: pass, fail with NCR, low confidence goes to review and a person confirms; summary shows the counts', async () => {
  must(await api('/api/config/reference/qm/VISION_CHECKPOINT', 'POST', { code: 'VC-WELD', active: true, fields: { name: 'Weld seam camera (e2e demo)', productionLine: 'L1', processStep: '0030 Welding', defectClasses: 'scratch,crack', onFail: 'RAISE_NCR', minConfidenceBp: 8000 } }), 'checkpoint');
  const shot = async (img) => must(await api('/api/qm/docs/VISIONRESULT', 'POST', { header: { checkpoint: 'VC-WELD', imageRef: img }, lines: [] }), 'vision');
  const ok1 = await shot('img/0001.png');
  const bad1 = await shot('img/0002.png?defect=crack@9300');
  const maybe = await shot('img/0003.png?defect=scratch@5000');
  expect(ok1.data.verdict === 'PASS' && bad1.data.verdict === 'FAIL' && maybe.data.verdict === 'REVIEW', 'verdicts');
  expect(!!bad1.data.ncr && !maybe.data.ncr, 'ncr only on the failure');
  await go('/qm/visionresult/' + maybe.number);
  await page.getByRole('button', { name: 'Human review of the result' }).click();
  await page.getByLabel('Decision').selectOption('CONFIRM_FAIL');
  await page.getByLabel('Human review of the result parameters').getByRole('button').click();
  await page.getByText('REVIEWED').first().waitFor();
  const after = must(await api('/api/qm/docs/VISIONRESULT/' + maybe.number), 'get');
  expect(after.data.finalVerdict === 'FAIL' && !!after.data.ncr, 'confirmed failure raises the NCR: ' + JSON.stringify(after.data).slice(0, 200));
  const ghost = await api('/api/qm/docs/VISIONRESULT', 'POST', { header: { checkpoint: 'VC-WELD', imageRef: 'img/ghost.png', productionOrder: 'PO-E2E-1', operation: '0030' }, lines: [] });
  expect(ghost.status === 422 && JSON.stringify(ghost.body).includes('does not exist'), 'a result must name a real production order: ' + JSON.stringify(ghost).slice(0, 200));
  expect((must(await api('/api/qm/vision/by-order/PO-E2E-1'), 'by order')).length === 0, 'nothing is stored for a refused result');
  await go('/qm/vision');
  await page.getByRole('heading', { name: 'Vision inspection summary' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Vision summary' }));
  expect(t.includes('VC-WELD') && t.includes('L1') && t.includes('0030 Welding'), 'summary ' + t);
  await page.screenshot({ path: `${SHOTS}/qm-vision-summary.png`, fullPage: true });
});

await step('CAPA due page lists an overdue action, reminders are queued once, and the supplier is notified from the report', async () => {
  const n = must(await api('/api/qm/docs/NCR', 'POST', { header: { title: 'Cracked housings (e2e)', severity: 'MAJOR', description: 'Cracks found', supplier: VENDOR }, lines: [] }), 'ncr');
  await act('NCR', n.number, 'analyse', { rootCause: 'Tool wear' });
  const past = new Date(Date.now() - 3 * 86400000).toISOString().slice(0, 10);
  await act('NCR', n.number, 'plan_action', { action: 'Replace the tool', owner: 'quality', dueDate: past });
  await go('/qm/capa');
  await page.getByRole('heading', { name: 'Corrective and preventive actions' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'CAPA due' }));
  expect(t.includes(n.number) && t.includes('OVERDUE'), 'overdue row ' + t);
  const r1 = must(await api('/api/qm/capa/remind', 'POST', {}), 'remind');
  const r2 = must(await api('/api/qm/capa/remind', 'POST', {}), 'remind again');
  expect(r1.sent >= 1 && r2.sent === 0, 'reminded once ' + JSON.stringify([r1, r2]));
  await go('/qm/ncr/' + n.number);
  await page.getByLabel('Notice to the supplier').fill('Please send your 8D report.');
  await page.getByRole('button', { name: 'Notify supplier' }).click();
  await page.getByRole('table', { name: 'Supplier notices' }).waitFor();
  const after = must(await api('/api/qm/docs/NCR/' + n.number), 'get');
  expect((after.data.supplierNotices ?? []).length === 1, 'one notice recorded');
  await page.screenshot({ path: `${SHOTS}/qm-capa-notice.png`, fullPage: true });
});

await step('a quality inspector sees the quality pages; a warehouse user does not see the SPC page', async () => {
  await logout();
  await login('quality', DEMO_PW);
  await go('/qm/spc');
  await page.getByRole('heading', { name: 'SPC charts' }).waitFor();
  await logout();
  await login('employee', DEMO_PW);
  await go('/qm/spc');
  await page.getByText('Not permitted').waitFor();
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\nquality e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
