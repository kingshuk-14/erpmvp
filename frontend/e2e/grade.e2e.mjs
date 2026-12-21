// Browser end-to-end of WP-04 (grade cost rates): timesheet approval needs a grade, labour cost of a project at grade rates, booking to Controlling, the HOURS and GOODS margin and quote costing by grade (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node grade.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const sheet = async (emp, week, project) => {
  const t = must(await api('/api/hcm/docs/TIMESHEET', 'POST', { header: { employee: emp, weekStart: week }, lines: [{ date: week, hours: 8, activity: project + '/1.1' }, { date: addDays(week, 1), hours: 7.5, activity: project + '/1.1' }, { date: addDays(week, 2), hours: 8, activity: project + '/1.2' }] }), 'timesheet').number;
  must(await api(`/api/hcm/docs/TIMESHEET/${t}/actions/submit`, 'POST', { params: {} }), 'submit');
  return t;
};
const addDays = (iso, n) => { const d = new Date(iso + 'T00:00:00Z'); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10); };
let CUST, PRJ, ANNA, TS1;

await login('admin', ADMIN_PW);

await step('setup: cost centre, two cost rates of grade G2 (the rate changes on 2026-11-18), a project with two leaf elements, an employee without a grade and a submitted timesheet', async () => {
  must(await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code: 'CC1000', active: true, fields: { name: 'Projects (e2e demo)', activityRatePerHour: 0, profitCentre: 'PC-1' } }), 'cc');
  must(await api('/api/config/reference/co/COST_RATE', 'POST', { code: 'G2-A', active: true, fields: { grade: 'G2', costPerHour: 50000, billPerHour: 120000, currency: 'INR', validFrom: '2026-04-01', validTo: '2026-11-17' } }), 'rate A');
  must(await api('/api/config/reference/co/COST_RATE', 'POST', { code: 'G2-B', active: true, fields: { grade: 'G2', costPerHour: 60000, billPerHour: 140000, currency: 'INR', validFrom: '2026-11-18' } }), 'rate B');
  CUST = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Grade Customer (e2e demo)', country: 'IN', roles: ['CUSTOMER'] }), 'customer').number;
  const wbs = [{ wbs: '1', name: 'Work' }, { wbs: '1.1', name: 'Design', parent: '1', budget: 500000000 }, { wbs: '1.2', name: 'Build', parent: '1', budget: 500000000 }];
  PRJ = must(await api('/api/ps/docs/PROJECT', 'POST', { header: { name: 'Implementation (e2e demo)', companyCode: '1000', startDate: '2026-10-01', endDate: '2027-03-31', currency: 'INR', costCentre: 'CC1000', customer: CUST }, lines: wbs }), 'project').number;
  must(await api(`/api/ps/docs/PROJECT/${PRJ}/actions/release`, 'POST', { params: {} }), 'release');
  ANNA = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Anna Grade (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Consultant', employmentType: 'PERMANENT', joiningDate: '2025-04-01' }, lines: [] }), 'employee').number;
  TS1 = await sheet(ANNA, '2026-11-16', PRJ);
});

await step('approving the timesheet of an employee without a grade is refused with a clear message in the browser, and the sheet stays submitted', async () => {
  await go('/hcm/timesheet/' + TS1);
  await page.getByRole('button', { name: 'Approve', exact: true }).first().click();
  await page.getByText(/has no grade, so the hours of timesheet/).waitFor();
  expect(must(await api('/api/hcm/docs/TIMESHEET/' + TS1), 'sheet').status === 'SUBMITTED', 'still submitted');
});

await step('after the grade is set by a job change the browser approval goes through', async () => {
  must(await api(`/api/hcm/docs/EMPLOYEE/${ANNA}/actions/changejob`, 'POST', { params: { effectiveDate: today, changeType: 'OTHER', grade: 'G2' } }), 'changejob');
  await go('/hcm/timesheet/' + TS1);
  await page.getByRole('button', { name: 'Approve', exact: true }).first().click();
  await expectStatus('APPROVED');
});
async function expectStatus(s) {
  for (let i = 0; i < 30; i++) { const t = must(await api('/api/hcm/docs/TIMESHEET/' + TS1), 'sheet'); if (t.status === s) { expect(s !== 'APPROVED' || t.data.gradeAtApproval === 'G2', 'grade stamped'); return; } await page.waitForTimeout(200); }
  throw new Error('timesheet never became ' + s);
}

await step('the project page values the 23.5 approved hours by work date: 4,000.00 + 3,750.00 + 4,800.00 = 12,550.00; booking is off so the button is disabled', async () => {
  await go('/ps/project/' + PRJ);
  const sum = page.getByTestId('labour-summary');
  await sum.waitFor();
  const t = await text(sum);
  expect(t.includes('23.5 hour(s)') && t.includes('ready to book 12,550.00') && t.includes('valued at bill rate 29,800.00'), t);
  const rows = page.getByRole('table', { name: 'Labour lines' }).locator('tbody tr');
  expect(await rows.count() === 3, 'three lines');
  expect((await text(rows.nth(0))).includes('G2-A') && (await text(rows.nth(0))).includes('4,000.00'), await text(rows.nth(0)));
  expect((await text(rows.nth(2))).includes('G2-B') && (await text(rows.nth(2))).includes('4,800.00'), await text(rows.nth(2)));
  expect(await page.getByRole('button', { name: 'Book ready lines to Controlling' }).isDisabled(), 'disabled while ps.labour_cost.enabled is off');
  expect((await page.locator('body').innerText()).includes('switched off'), 'says why');
  expect(await page.getByTestId('labour-unrated').count() === 0, 'nothing unrated');
});

await step('the profitability analysis shows the labour column and the HOURS basis: margin -12,550.00 on the project (no revenue yet)', async () => {
  await go('/co/profitability');
  await page.getByLabel('Analyse by').selectOption('project');
  const row = page.getByRole('table', { name: 'Profitability' }).locator('tbody tr', { hasText: PRJ });
  await row.waitFor();
  const t = await text(row);
  expect(t.includes('12,550.00') && t.includes('-12,550.00'), t);
  expect((await text(page.getByTestId('profit-basis'))).includes('HOURS'), 'basis shown');
});

await step('with the flag on, booking creates three LABOUR cost bookings in Controlling; a second click books nothing and the margin is unchanged', async () => {
  await cfg('ps.labour_cost.enabled', true);
  await go('/ps/project/' + PRJ);
  await page.getByTestId('labour-summary').waitFor();
  const btn = page.getByRole('button', { name: 'Book ready lines to Controlling' });
  expect(!(await btn.isDisabled()), 'enabled now');
  await btn.click();
  await page.getByText('Labour cost booked to Controlling.').waitFor();
  await page.waitForFunction(() => /already booked 12,550\.00/.test(document.body.innerText));
  const costs = must(await api('/api/ps/docs/PSCOST?q=' + PRJ), 'bookings').filter((c) => c.data.costElement === 'LABOUR');
  expect(costs.length === 3 && costs.reduce((a, c) => a + c.amount, 0) === 1255000, JSON.stringify(costs.map((c) => c.amount)));
  expect(must(await api('/api/ps/projects/' + PRJ + '/reconciliation'), 'reconciliation').reconciled === true, 'in Controlling at their own amount');
  expect(await btn.isDisabled(), 'nothing left to book');
  await go('/co/profitability');
  await page.getByLabel('Analyse by').selectOption('project');
  const row = page.getByRole('table', { name: 'Profitability' }).locator('tbody tr', { hasText: PRJ });
  await row.waitFor();
  expect((await text(row)).includes('-12,550.00'), 'still -12,550.00 and not twice: ' + (await text(row)));
});

await step('on the GOODS basis the same booked hours are a posted project cost and the labour column is empty', async () => {
  await cfg('co.margin.basis', 'GOODS');
  await go('/co/profitability');
  await page.getByLabel('Analyse by').selectOption('project');
  const row = page.getByRole('table', { name: 'Profitability' }).locator('tbody tr', { hasText: PRJ });
  await row.waitFor();
  expect((await text(page.getByTestId('profit-basis'))).includes('GOODS'), 'basis shown');
  const cells = (await row.locator('td').allInnerTexts()).map((s) => s.trim());
  expect(cells[4] === '12,550.00' && cells[5] === '0.00', cells.join(' | '));
  await cfg('co.margin.basis', 'HOURS');
});

await step('hours of a grade without a rate are called out on the project page and on the profitability analysis, never costed at zero', async () => {
  const g9 = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Gee Nine (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Consultant', grade: 'G9', employmentType: 'PERMANENT', joiningDate: '2025-04-01' }, lines: [] }), 'g9').number;
  const t = await sheet(g9, '2026-11-23', PRJ);
  must(await api(`/api/hcm/docs/TIMESHEET/${t}/actions/approve`, 'POST', { params: {} }), 'approve');
  await go('/ps/project/' + PRJ);
  const un = page.getByTestId('labour-unrated');
  await un.waitFor();
  expect((await text(un)).includes('23.5 hour(s) could not be costed'), await text(un));
  await go('/co/profitability');
  await page.getByTestId('profit-warning').waitFor();
  expect((await text(page.getByTestId('profit-warning'))).includes('23.500 hours'), await text(page.getByTestId('profit-warning')));
});

await step('quote costing by grade: a grade without a rate is refused; with a rate and no history there is no guess', async () => {
  await go('/sd/costing');
  await page.getByRole('form', { name: 'Quote costing' }).waitFor();
  await page.getByLabel('Material').fill('SERVICE-HOUR');
  await page.getByLabel('Costing grade').fill('G7');
  await page.getByRole('button', { name: 'Suggest' }).click();
  await page.getByText(/Grade G7 has no cost rate today/).waitFor();
  await page.getByLabel('Costing grade').fill('G2');
  await page.getByRole('button', { name: 'Suggest' }).click();
  await page.getByLabel('Costing result').waitFor();
  expect((await text(page.getByLabel('Costing result'))).includes('NO HISTORY'), 'no history, no guess');
});

await step('the cost rates are maintained as reference data and the employee form carries the grade', async () => {
  const rates = must(await api('/api/config/reference/co/COST_RATE'), 'rates');
  expect(rates.length >= 2 && rates.some((r) => r.number === 'G2-B'), 'listed');
  const bad = await api('/api/config/reference/co/COST_RATE', 'POST', { code: 'G2-C', active: true, fields: { grade: 'G2', costPerHour: 70000, currency: 'INR', validFrom: '2026-11-01' } });
  expect(bad.status < 300, 'an overlapping row is accepted as data');
  const r = await api('/api/ps/projects/' + PRJ + '/labour-cost');
  expect(r.status === 422 && JSON.stringify(r.body).includes('both cover grade G2') && JSON.stringify(r.body).includes('G2-C'), 'but every lookup that meets it refuses, naming the rows: ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 200));
  await go('/hcm/employee/' + ANNA);
  await page.getByText('Consultant').first().waitFor();
  const body = await page.locator('body').innerText();
  expect(/Grade/.test(body) && /\bG2\b/.test(body), 'grade is shown: ' + body.slice(0, 600).replace(/\s+/g, ' '));
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\ngrade e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
