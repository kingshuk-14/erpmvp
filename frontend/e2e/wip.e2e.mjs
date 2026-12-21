// Browser end-to-end of WP-07 (unbilled revenue and WIP): approved hours at bill rates plus a project cost, one partially billed project, the reconciliation, the banner, the CSV journal template, and nothing posted or booked (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node wip.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync, readFileSync } from 'node:fs';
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
const sheet = async (emp, week, project) => {
  const t = must(await api('/api/hcm/docs/TIMESHEET', 'POST', { header: { employee: emp, weekStart: week }, lines: [{ date: week, hours: 8, activity: project + '/1.1' }, { date: addDays(week, 1), hours: 7.5, activity: project + '/1.1' }, { date: addDays(week, 2), hours: 8, activity: project + '/1.2' }] }), 'timesheet').number;
  must(await api(`/api/hcm/docs/TIMESHEET/${t}/actions/submit`, 'POST', { params: {} }), 'submit');
  return t;
};
const addDays = (iso, n) => { const d = new Date(iso + 'T00:00:00Z'); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10); };
let CUST, PRJ, EMP;

await login('admin', ADMIN_PW);

await step('setup: rates with a bill rate, a project, an approved week (23.5 h = 29,800.00 at bill rate), a 3,000.00 project cost and a billing plan with the first of two stages invoiced (10,000.00)', async () => {
  must(await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code: 'CC1000', active: true, fields: { name: 'Projects (e2e demo)', activityRatePerHour: 0, profitCentre: 'PC-1' } }), 'cc');
  must(await api('/api/config/reference/co/COST_RATE', 'POST', { code: 'G2-A', active: true, fields: { grade: 'G2', costPerHour: 50000, billPerHour: 120000, currency: 'INR', validFrom: '2026-04-01', validTo: '2026-11-17' } }), 'rate A');
  must(await api('/api/config/reference/co/COST_RATE', 'POST', { code: 'G2-B', active: true, fields: { grade: 'G2', costPerHour: 60000, billPerHour: 140000, currency: 'INR', validFrom: '2026-11-18' } }), 'rate B');
  CUST = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'WIP Customer (e2e demo)', country: 'IN', roles: ['CUSTOMER'] }), 'customer').number;
  const wbs = [{ wbs: '1', name: 'Work' }, { wbs: '1.1', name: 'Design', parent: '1', budget: 500000000 }, { wbs: '1.2', name: 'Build', parent: '1', budget: 500000000 }];
  PRJ = must(await api('/api/ps/docs/PROJECT', 'POST', { header: { name: 'WIP project (e2e demo)', companyCode: '1000', startDate: '2026-10-01', endDate: '2027-03-31', currency: 'INR', costCentre: 'CC1000', customer: CUST }, lines: wbs }), 'project').number;
  must(await api(`/api/ps/docs/PROJECT/${PRJ}/actions/release`, 'POST', { params: {} }), 'release');
  EMP = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Wip Anna (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Consultant', grade: 'G2', employmentType: 'PERMANENT', joiningDate: '2025-04-01' }, lines: [] }), 'employee').number;
  const t = await sheet(EMP, '2026-11-16', PRJ);
  must(await api(`/api/hcm/docs/TIMESHEET/${t}/actions/approve`, 'POST', { params: {} }), 'approve');
  must(await api('/api/ps/docs/PSCOST', 'POST', { header: { project: PRJ, wbs: '1.1', companyCode: '1000', postingDate: '2026-11-10', amount: 300000, currency: 'INR', costElement: 'Subcontract (e2e demo)' }, lines: [] }), 'cost');
  const pl = must(await api('/api/ps/docs/BILLPLAN', 'POST', { header: { project: PRJ, contractValue: 2000000, advanceBp: 0, retentionBp: 0 }, lines: [{ name: 'Stage 1', percentBp: 5000 }, { name: 'Stage 2', percentBp: 5000 }] }), 'plan').number;
  must(await api(`/api/ps/docs/BILLPLAN/${pl}/actions/activate`, 'POST', { params: {} }), 'activate');
  must(await api(`/api/ps/docs/BILLPLAN/${pl}/actions/achieve`, 'POST', { params: { line: 1, on: today, evidence: 'Sign-off (e2e demo)' } }), 'achieve');
  must(await api(`/api/ps/docs/BILLPLAN/${pl}/actions/invoice_stage`, 'POST', { params: { line: 1 } }), 'invoice');
});

const costCount = async () => must(await api('/api/ps/docs/PSCOST?q=' + PRJ), 'costs').length;
let COSTS0;

await step('the WIP page shows the banner and the reconciliation: billed 0.00 + 10,000.00 + unbilled 22,800.00 = 32,800.00 recognised to date', async () => {
  COSTS0 = await costCount();
  await go('/ps/wip');
  await page.getByLabel('WIP from').fill('2026-11-01');
  await page.getByLabel('WIP to').fill(today);
  const banner = page.getByTestId('wip-banner');
  await banner.waitFor();
  expect((await text(banner)).includes('NOT POSTED') && (await text(banner)).includes('Nothing was posted'), await text(banner));
  const rec = page.getByTestId('wip-rec-' + PRJ);
  await rec.waitFor();
  const t = await text(rec);
  expect(t.includes('billed in the period 10,000.00') && t.includes('unbilled at the period end 22,800.00') && t.includes('revenue recognised to date 32,800.00') && !t.includes('DOES NOT ADD UP'), t);
  expect((await text(page.getByTestId('wip-total-INR'))).includes('22,800.00'), 'total');
});

await step('the month table applies billing to the oldest work first and values the hours at bill rate', async () => {
  const rows = page.getByRole('table', { name: 'WIP of ' + PRJ }).locator('tbody tr');
  expect(await rows.count() === 1, 'one month (November 2026)');
  const t = await text(rows.nth(0));
  expect(t.includes('23.5') && t.includes('15,550.00') && t.includes('32,800.00') && t.includes('10,000.00') && t.includes('22,800.00'), t);
});

await step('the journal template downloads as CSV: Dr and Cr of 2,280,000 minor units, the account keys, the total, the banner and a blank sign-off block', async () => {
  const dl = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Download journal template (CSV)' }).click();
  const d = await dl;
  expect(/^wip-journal-1000-.*\.csv$/.test(d.suggestedFilename()), d.suggestedFilename());
  const csv = readFileSync(await d.path(), 'utf8');
  expect(csv.includes('NOT POSTED') && csv.includes(',UNBILLED_REVENUE,Dr,' + PRJ + ',2280000,') && csv.includes(',PROJECT_REVENUE,Cr,' + PRJ + ',,2280000,'), csv.slice(0, 700));
  expect(csv.includes('Total,,,,2280000,2280000') && csv.includes('Reviewed by (CA),\n') && csv.includes('Signature,\n'), 'total and blank sign-off');
  await page.getByText(/nothing was posted/).first().waitFor();
});

await step('nothing was posted or booked: the project has the same cost bookings as before and the labour is still only a read-only valuation', async () => {
  expect(await costCount() === COSTS0, 'no booking was created');
  const r = must(await api(`/api/ps/wip?company=1000&from=2026-11-01&to=${today}`), 'report');
  expect(r.posts === false, 'the report says it posts nothing');
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\nwip e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
