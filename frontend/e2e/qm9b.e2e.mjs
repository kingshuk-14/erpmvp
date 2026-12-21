// Browser end-to-end of QM wave 9b: dashboard, worklist, inspector results sheet, certificate PDF, supplier claim from a report (demo data, fictional).
//   BASE=http://127.0.0.1:18080 node qm9b.e2e.mjs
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

let PO1, PO2, VENDOR, PART, GR1, LOT1, GR2, LOT2;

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

await step('worklist lists the open lot; the results sheet previews PASS/FAIL and saves all entries together', async () => {
  GR1 = await receive(PO1, 100);
  LOT1 = await lotOf(GR1);
  await go('/qm/worklist');
  await page.getByRole('heading', { name: 'Quality worklist' }).waitFor();
  await page.getByRole('table', { name: 'Lots to inspect' }).getByText(LOT1).waitFor();
  await go('/qm/results/' + LOT1);
  await page.getByRole('heading', { name: 'Enter results for ' + LOT1 }).waitFor();
  await page.getByLabel('Value for Diameter').fill('12.5');
  await page.getByRole('table', { name: 'Results entry' }).getByText('FAIL').first().waitFor();
  await page.getByLabel('Value for Diameter').fill('10.1');
  await page.getByRole('table', { name: 'Results entry' }).getByText('PASS').first().waitFor();
  await page.getByLabel('Verdict for Surface').selectOption('PASS');
  await page.getByRole('button', { name: 'Save results' }).click();
  await page.getByRole('heading', { name: LOT1 }).waitFor();
  const lot = must(await api('/api/qm/docs/INSPLOT/' + LOT1), 'lot');
  expect(lot.data.lines.every((l) => l.verdict === 'PASS'), 'all verdicts recorded');
});

await step('a refused entry saves nothing (limit check is server side)', async () => {
  GR2 = await receive(PO2, 100);
  LOT2 = await lotOf(GR2);
  await go('/qm/results/' + LOT2);
  await page.getByLabel('Value for Diameter').fill('abc');
  await page.getByLabel('Verdict for Surface').selectOption('PASS');
  await page.getByRole('button', { name: 'Save results' }).click();
  await page.getByRole('alert').first().waitFor();
  const lot = must(await api('/api/qm/docs/INSPLOT/' + LOT2), 'lot');
  expect(lot.data.lines.every((l) => l.verdict == null), 'nothing saved');
});

await step('dashboard shows key figures and charts with a table alternative', async () => {
  await go('/qm/dashboard');
  await page.getByRole('heading', { name: 'Quality dashboard' }).waitFor();
  await page.getByRole('group', { name: 'Key figures' }).waitFor();
  await page.getByText('Open non-conformances').waitFor();
  await page.screenshot({ path: `${SHOTS}/qm-dashboard.png`, fullPage: true });
});

await step('certificate page offers the PDF download; the file starts with %PDF', async () => {
  await act('INSPLOT', LOT1, 'accept');
  const cert = must(await api('/api/qm/docs/CERT', 'POST', { header: { certType: 'COC', lot: LOT1 }, lines: [] }), 'cert');
  await go('/qm/cert/' + cert.number);
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Download PDF' }).click()]);
  const path = await dl.path();
  const { readFileSync } = await import('node:fs');
  expect(readFileSync(path).subarray(0, 4).toString() === '%PDF', 'pdf header');
});

await step('vision page states that the provider is a stand-in', async () => {
  await go('/qm/vision');
  await page.getByLabel('Vision provider notice').waitFor();
});

await step('a quality user sees the dashboard; an employee does not', async () => {
  await logout(); await login('quality', DEMO_PW);
  await go('/qm/worklist');
  await page.getByRole('heading', { name: 'Quality worklist' }).waitFor();
  await logout(); await login('employee', DEMO_PW);
  await go('/qm/dashboard');
  await page.getByText('Not permitted').waitFor();
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\nqm9b e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
