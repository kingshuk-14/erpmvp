// Browser end-to-end of the wave 9b production depth: scan terminal (clock, steps, issue, confirm), cost sheet, traveller barcodes, MRP exceptions, levelling, OEE charts. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node pp9.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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



let FG, A, PRD;
await login('admin', ADMIN_PW);
await step('setup: terminal flag on, product with BOM, routing and a released order', async () => {
  for (const key of ['pp.terminal.enabled', 'pp.mrp.exceptions_enabled']) {
    const d = must(await api('/api/config/drafts', 'POST', { key, value: true, comment: 'e2e pp9' }), 'draft ' + key);
    must(await api('/api/config/activate', 'POST', { key, version: d.version }), 'activate ' + key);
  }
  const mat = async (n) => must(await api('/api/masterdata/materials', 'POST', { description: n + ' (fictional demo)', materialType: 'RAW', baseUom: 'EA' }), n).number;
  FG = await mat('Pump'); A = await mat('Casing');
  const bom = must(await api('/api/plm/docs/BOM', 'POST', { header: { material: FG, plant: '1010', version: '1', validFrom: '2026-01-01', baseQty: 1, uom: 'EA' }, lines: [{ component: A, qty: 1, uom: 'EA' }] }), 'bom');
  await act('BOM', bom.number, 'release');
  const rt = must(await api('/api/plm/docs/ROUTING', 'POST', { header: { material: FG, plant: '1010', version: '1', validFrom: '2026-01-01' }, lines: [{ operation: 10, workCentre: 'WC-ASSEMBLY', description: 'Assemble', setupMinutes: 10, runMinutes: 2 }] }), 'rt');
  await act('ROUTING', rt.number, 'release');
  PRD = must(await api('/api/pp/docs/PRODORDER', 'POST', { header: { material: FG, plant: '1010', companyCode: '1000', storageLocation: '0001', qty: 5, docDate: today, currency: 'INR', dueDate: today }, lines: [] }), 'prd').number;
  await act('PRODORDER', PRD, 'release', {}, 'pp');
  must(await api(`/api/pp/orders/${PRD}/schedule`, 'POST', {}), 'schedule');
});
await step('terminal: a typed code opens the order; start, then stop with pieces', async () => {
  await page.setViewportSize({ width: 820, height: 1100 });
  await go('/pp/terminal');
  await page.getByLabel('Scan or type a code').fill(PRD + '/10');
  await page.keyboard.press('Enter');
  await page.getByRole('button', { name: 'Start operation 10' }).click();
  await page.getByText(/running since/).first().waitFor();
  await page.getByLabel('Pieces produced').fill('5');
  await page.getByLabel('Minutes override').fill('15');
  await page.getByRole('button', { name: /Stop/ }).first().click();
  await page.getByText(/confirmed|stopped|recorded/i).first().waitFor();
  const o = must(await api(`/api/pp/docs/PRODORDER/${PRD}`), 'order');
  expect(o.status === 'IN_PROGRESS' || o.status === 'RELEASED', 'order status ' + o.status);
});
await step('terminal: an unknown code is refused, not guessed', async () => {
  await go('/pp/terminal');
  await page.getByLabel('Scan or type a code').fill('PRD-9999999');
  await page.keyboard.press('Enter');
  await page.getByRole('alert').first().waitFor();
});
await step('cost sheet and traveller with barcodes are on the order page', async () => {
  await page.setViewportSize({ width: 1360, height: 1000 });
  await go('/pp/prodorder/' + PRD);
  await page.getByRole('heading', { name: 'Cost sheet' }).waitFor();
  await page.getByRole('table', { name: 'Operations planned against actual' }).waitFor();
  await page.getByRole('heading', { name: 'Traveller' }).waitFor();
  await page.getByLabel(`Barcode ${PRD}/10`).waitFor();
});
await step('MRP run page shows exception messages and convert-together', async () => {
  const run = must(await api('/api/pp/mrp/run', 'POST', { plant: '1010', companyCode: '1000', storageLocation: '0001', horizonDays: 30 }), 'mrp');
  const no = run.number;
  await go('/pp/mrprun/' + no);
  await page.getByRole('heading', { name: 'Exception messages' }).waitFor();
  await page.getByRole('heading', { name: 'Convert planned orders together' }).waitFor();
});
await step('capacity page offers levelling suggestions, OEE page draws the charts', async () => {
  await go('/pp/capacity');
  await page.getByRole('heading', { name: 'Levelling suggestions' }).waitFor();
  await go('/pp/oee');
  await page.getByText('Plant OEE').first().waitFor();
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
