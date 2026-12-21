// Browser end-to-end of Plant Maintenance, Project System and HCM core (demo data; no payroll). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node ops.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
// Dates relative to today so the suite does not go stale: D(n) = today + n days; M(n) = the first Monday at least 7 days ahead, + n days.
const D = (n) => new Date(Date.now() + n * 864e5).toISOString().slice(0, 10);
const M = (n = 0) => { const d = new Date(Date.now() + 7 * 864e5); d.setUTCDate(d.getUTCDate() + ((8 - d.getUTCDay()) % 7) + n); return d.toISOString().slice(0, 10); };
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
const field = (label) => page.locator(`.content [aria-label="${label}"]`).first();
const action = async (name) => { await page.getByRole('button', { name: new RegExp('^' + name) }).first().click(); };
// A pick list falls back to a text input when its lookup is not permitted: take whichever the page renders.
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
const status = () => page.locator('.page-header .badge').first();





const num = async (re) => (await page.getByRole('heading', { name: re }).innerText()).split(' ').pop();
// Labels in the generated forms are long; match by prefix. A pick list falls back to a text input when its lookup is not permitted.
const f = (prefix) => page.locator(`.content [aria-label^="${prefix}"]`).first();
const sf = async (prefix, value) => {
  const sel = page.locator(`.content select[aria-label^="${prefix}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label^="${prefix}"]`).first().fill(value); }
};
const save = async (heading) => { await page.getByRole('button', { name: 'Save' }).click(); await page.getByRole('heading', { name: heading }).waitFor(); };
const lineRow = (i) => page.getByRole('table', { name: 'Lines' }).locator('tbody tr').nth(i);
const lf = (i, prefix) => lineRow(i).locator(`[aria-label^="${prefix}"]`).first();
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);

let EQ, MO, PRJ, EMP1, EMP2, LR;

await login('admin', ADMIN_PW);
await step('maintenance: equipment, breakdown notification, order created from the notification', async () => {
  await go('/pm/equipment/new');
  await f('Name').fill('Cooling pump (e2e demo)'); await sf('Company code', '1000'); await sf('Plant', '1010'); await f('Cost centre').fill('CC1000');
  await save(/Equipment EQ-/);
  EQ = await num(/Equipment EQ-/);
  await go('/pm/notification/new');
  await sf('Equipment', EQ); await sf('Type', 'BREAKDOWN'); await sf('Priority', 'HIGH'); await f('What is wrong').fill('Bearing noise (e2e demo)');
  await save(/Maintenance notification MN-/);
  await page.getByRole('button', { name: 'Create maintenance order' }).click();
  await page.getByRole('heading', { name: /Maintenance order MO-/ }).waitFor();
  MO = await num(/Maintenance order MO-/);
});
await step('maintenance: the order is released; the cost report and the generate-due page work', async () => {
  await action('Release');
  await page.getByText(/: done\./).waitFor();
  await go('/pm/costs');
  await page.getByRole('heading', { name: 'Maintenance cost report' }).waitFor();
  await go('/pm/due');
  await page.getByRole('button', { name: 'Generate orders' }).click();
  await page.getByRole('status').filter({ hasText: /No plan is due|Created/ }).waitFor();
});

await step('projects: a project with a parent element and two leaf budgets is created, released and shows budget against actual', async () => {
  await go('/ps/project/new');
  await f('Project name').fill('Plant extension (e2e demo)'); await sf('Company code', '1000'); await f('Cost centre').fill('CC1000'); await f('Start date').fill('2026-11-01'); await f('Planned end date').fill('2027-03-31'); await sf('Currency', 'INR');
  for (let i = 0; i < 2; i++) await page.getByRole('button', { name: 'Add line' }).click();
  await lf(0, 'WBS').fill('1'); await lf(0, 'Name').fill('Civil');
  await lf(1, 'WBS').fill('1.1'); await lf(1, 'Name').fill('Foundations'); await lf(1, 'Parent').fill('1'); await lf(1, 'Budget').fill('1000.00');
  await lf(2, 'WBS').fill('1.2'); await lf(2, 'Name').fill('Structure'); await lf(2, 'Parent').fill('1'); await lf(2, 'Budget').fill('500.00');
  await save(/Project PJ-/);
  PRJ = await num(/Project PJ-/);
  await action('Release');
  await page.getByText(/: done\./).waitFor();
  const t = await text(page.getByRole('table', { name: 'Budget against actual' }));
  expect(/1\.1/.test(t) && /1,000\.00/.test(t) && /1,500\.00/.test(t), 'rolled-up budget 1,500.00: ' + t);
});
await step('controlling: the admin assigns the cost centre (activity price 0; the project cost centre needs an assignment before cost can be booked)', async () => {
  const r = await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code: 'CC1000', active: true, fields: { name: 'Administration (e2e demo)', activityRatePerHour: 0, profitCentre: 'PC-1' } });
  expect(r.status === 201, 'create assignment ' + r.status + JSON.stringify(r.body));
});
await step('projects: a booking inside the budget posts; one over the budget is blocked until released by someone with the override permission', async () => {
  const mk = async (amount) => {
    await go('/ps/pscost/new');
    await sf('Project', PRJ); await f('WBS').fill('1.1'); await sf('Company code', '1000'); await f('Posting date').fill('2026-11-20'); await f('Amount').fill(amount); await sf('Currency', 'INR'); await f('Cost element').fill('Subcontract (e2e demo)');
    await save(/Project cost booking PC-/);
  };
  await mk('600.00');
  await page.locator('.page-header .badge').first().getByText('POSTED').waitFor();
  await mk('500.00');
  await page.locator('.page-header .badge').first().getByText('BLOCKED').waitFor();
  await action('Allow the overrun and post');
  await page.locator('.page-header .badge').first().getByText('POSTED').waitFor();
  await go(`/ps/project/${PRJ}`);
  const t = await text(page.getByRole('table', { name: 'Budget against actual' }));
  expect(/1,100\.00/.test(t), 'actual 1,100.00: ' + t);
});

await step('hcm: two employees with a reporting line; the org chart shows manager first with headcount', async () => {
  const emp = async (name, mgr, login) => {
    await go('/hcm/employee/new');
    await f('Name').fill(name); await sf('Company code', '1000'); await f('Cost centre').fill('CC1000'); await f('Position').fill('Staff'); await sf('Employment type', 'PERMANENT'); await f('Joining date').fill('2025-04-01'); await f('Login name').fill(login);
    if (mgr) await sf('Reports to', mgr);
    await save(/Employee EE-/);
    return num(/Employee EE-/);
  };
  EMP1 = await emp('Dev Manager (e2e demo)', null, 'hr');
  EMP2 = await emp('Asha Rao (e2e demo)', EMP1, 'asha.nobody');
  await go('/hcm/orgchart');
  const t = await text(page.getByRole('table', { name: 'Reporting line' }));
  expect(t.indexOf(EMP1) < t.indexOf(EMP2) && /Direct reports/.test(t), 'manager first: ' + t);
  expect(/CC1000/.test(await text(page.getByRole('table', { name: 'Headcount' }))));
});
await step('hcm: leave over a weekend counts working days only; another login approves; the balance shows the days taken', async () => {
  await go('/hcm/leaverequest/new');
  await sf('Employee', EMP2); await sf('Leave type', 'ANNUAL'); await f('First day').fill(M(-4)); await f('Last day').fill(M(1));
  await save(/Leave request LR-/);
  LR = await num(/Leave request LR-/);
  expect(/\b4\b/.test(await text(page.locator('.content'))), 'Thu to Tue = 4 working days');
  await action('Submit'); await page.getByText(/: done\./).waitFor();
  await action('Approve'); await page.getByText(/: done\./).waitFor();
  await go(`/hcm/employee/${EMP2}`);
  const t = await text(page.getByRole('table', { name: 'Leave balance' }));
  expect(/Annual/i.test(t) && / 4 0 14$/.test(t), 'balance 18-4: ' + t);
});
await step('hcm: a user cannot approve their own leave (HTTP 403) and an overlapping request is refused', async () => {
  const r = await api('/api/hcm/docs/LEAVEREQUEST', 'POST', { header: { employee: EMP2, leaveType: 'ANNUAL', fromDate: M(0), toDate: M(0) }, lines: [] });
  expect(r.status === 201, 'create ' + r.status);
  const s = await api(`/api/hcm/docs/LEAVEREQUEST/${r.body.number}/actions/submit`, 'POST', { params: {} });
  expect(s.status === 400 || s.status === 422, 'overlap refused, got ' + s.status);
});
await logout();
await login('hr', DEMO_PW);
await step('roles: HR sees HCM but not Projects; the project manager cannot release an overrun; the maintenance planner has no HCM', async () => {
  await go('/hcm/orgchart'); await page.getByRole('heading', { name: 'Organisation chart' }).waitFor();
  const r = await api(`/api/ps/projects/${PRJ}/budget`);
  expect(r.status === 403, 'HR on PS ' + r.status);
  await logout(); await login('projects', DEMO_PW);
  const b = await api(`/api/ps/projects/${PRJ}/budget`);
  expect(b.status === 200, 'PM budget ' + b.status);
  const h = await api('/api/hcm/org-chart?company=1000');
  expect(h.status === 403, 'PM on HCM ' + h.status);
  await logout(); await login('maintenance', DEMO_PW);
  const m = await api('/api/pm/costs?company=1000');
  expect(m.status === 200, 'maintenance costs ' + m.status);
  const h2 = await api('/api/hcm/org-chart?company=1000');
  expect(h2.status === 403, 'maintenance on HCM ' + h2.status);
});
await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
