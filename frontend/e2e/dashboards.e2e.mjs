// Browser end-to-end of WP-14 (role dashboards): the four role views, publishing only with co.dashboard.publish, the reconciliation tile and the drill-down portfolio to project to WBS to activity for every role (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node dashboards.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const PW = 'Wp14-role-view-pw-1';
const ROLES = [
  { code: 'PMO', user: 'e2epmo', slug: 'pmo', perms: ['ps.module.access', 'ps.project.read', 'ps.portfolio.read', 'ps.budget.read', 'ps.reconciliation.read'] },
  { code: 'DELIVERY_HEAD', user: 'e2edh', slug: 'delivery-head', perms: ['ps.module.access', 'ps.project.read', 'ps.portfolio.read', 'ps.budget.read', 'hcm.labour.read'] },
  { code: 'PM', user: 'e2epm', slug: 'pm', perms: ['ps.module.access', 'ps.project.read', 'ps.portfolio.read', 'ps.budget.read'] },
  { code: 'FINANCE', user: 'e2efin', slug: 'finance-role', perms: ['fi.report.read', 'ps.module.access', 'ps.project.read', 'ps.portfolio.read', 'ps.budget.read', 'ps.reconciliation.read'] },
];
let project;

await step('setup: a project with a WBS, a booking and an activity, and one user per role view', async () => {
  await login('admin', ADMIN_PW);
  expect((await api('/api/org/units', 'POST', { type: 'COST_CENTRE', code: 'CCE14', name: 'Projects (e2e)', parentCode: '1000', active: true })).status === 201, 'cost centre');
  expect((await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code: 'CCE14', active: true, fields: { name: 'Projects (e2e)', activityRatePerHour: 0, profitCentre: 'PC-1' } })).status === 201, 'assignment');
  const prj = await api('/api/ps/docs/PROJECT', 'POST', { header: { name: 'Plant (e2e dashboards)', companyCode: '1000', startDate: '2026-11-30', endDate: '2027-03-31', currency: 'INR', costCentre: 'CCE14' }, lines: [{ wbs: '1', name: 'Works' }, { wbs: '1.1', name: 'Design', parent: '1', budget: 100000 }] });
  expect(prj.status === 201, 'project ' + JSON.stringify(prj.body)); project = prj.body.number;
  expect((await api(`/api/ps/docs/PROJECT/${project}/actions/release`, 'POST', { params: {} })).status === 200, 'release');
  expect((await api('/api/ps/docs/PSCOST', 'POST', { header: { project, wbs: '1.1', companyCode: '1000', postingDate: '2026-11-10', amount: 40000, currency: 'INR', costElement: 'Subcontract (e2e)' }, lines: [] })).status === 201, 'cost');
  expect((await api('/api/ps/docs/PSNETWORK', 'POST', { header: { project, name: 'Main (e2e)', companyCode: '1000', startDate: '2026-11-30' }, lines: [{ id: 'A10', name: 'Detail design', wbs: '1.1', duration: 5 }] })).status === 201, 'network');
  for (const r of ROLES) {
    expect((await api('/api/iam/roles', 'POST', { code: 'E2E_' + r.code, name: 'E2E ' + r.code, description: 'e2e' })).status === 201, 'role');
    expect((await api('/api/iam/roles/E2E_' + r.code + '/permissions', 'PUT', { permissions: r.perms })).status === 200, 'perms');
    expect((await api('/api/iam/users', 'POST', { username: r.user, displayName: r.user, password: PW, roles: ['E2E_' + r.code], scopes: { COMPANY_CODE: ['1000'] } })).status === 201, 'user');
  }
  await logout();
});

for (const r of ROLES) {
  await step(`${r.code}: the role view shows in the menu and drill-down reaches the activity`, async () => {
    await login(r.user, PW);
    await go('/dashboards/role/' + r.slug);
    await page.getByRole('heading', { level: 1 }).waitFor();
    expect(/built-in default/.test(await page.locator('main').innerText()), 'default layout label');
    await page.getByRole('link', { name: 'Drill down' }).click();
    await page.getByRole('link', { name: project }).first().click();
    await page.getByText('WBS elements').first().waitFor();
    await page.getByRole('link', { name: '1.1' }).first().click();
    await page.getByRole('cell', { name: 'A10' }).waitFor();
    expect(/Detail design/.test(await page.locator('main').innerText()), 'activity name');
    expect(/40000/.test(await page.locator('main').innerText()), 'booked cost on the element');
    expect(!/co\.dashboard\.publish/.test(await page.locator('main').innerText()), 'no publish panel text leak');
    expect((await page.getByRole('button', { name: 'Publish layout' }).count()) === 0, 'no publish control for a user without the permission');
    await logout();
  });
}

await step('PMO and Finance see the reconciliation on the project page; Delivery Head and PM do not', async () => {
  for (const r of ROLES) {
    await login(r.user, PW);
    await go(`/dashboards/drill/${project}`);
    await page.getByText('WBS elements').first().waitFor();
    const shown = (await page.getByTestId('recon-summary').count()) > 0;
    expect(shown === r.perms.includes('ps.reconciliation.read'), `${r.code} reconciliation visibility`);
    if (shown) expect(/variance 40000/.test(await page.getByTestId('recon-summary').innerText()), 'variance is the unposted project cost');
    await logout();
  }
});

await step('a user without the permission cannot publish (API) and an administrator publishes a template and withdraws it', async () => {
  await login('e2epm', PW);
  expect((await api('/api/co/dashboards/layouts/PM/publish', 'POST', { template: 'MARGIN_AND_BILLING' })).status === 403, 'publish refused');
  await logout();
  await login('admin', ADMIN_PW);
  await go('/dashboards/role/pm');
  await page.getByRole('button', { name: 'Publish layout' }).waitFor();
  await page.getByLabel('Template').selectOption('MARGIN_AND_BILLING');
  await page.getByRole('button', { name: 'Publish layout' }).click();
  await page.getByRole('status').filter({ hasText: 'Layout published' }).waitFor();
  await page.getByText(/published by admin/).first().waitFor();
  await page.getByRole('button', { name: 'Withdraw published layout' }).click();
  await page.getByText(/built-in default/).first().waitFor();
  await logout();
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
