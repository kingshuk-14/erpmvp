// Browser end-to-end of HCM: self-service and manager inbox, goal alignment, compliance training, surveys, analytics (demo data; no payroll). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node hcm.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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


let BOSS, WORKER, G1, G2, SV;
const must = (r, what) => { expect(r.status >= 200 && r.status < 300, `${what}: HTTP ${r.status} ${JSON.stringify(r.body)?.slice(0, 200)}`); return r.body; };

await login('admin', ADMIN_PW);
await step('setup: manager and employee are created and linked to their logins; a goal tree, a compliance rule and a survey exist', async () => {
  await go('/hcm/orgchart');
  BOSS = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Mia Manager (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Team lead', employmentType: 'PERMANENT', joiningDate: '2024-01-15', userName: 'manager', gender: 'FEMALE' }, lines: [] }), 'boss').number;
  WORKER = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Eli Employee (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Analyst', employmentType: 'PERMANENT', joiningDate: '2025-03-01', manager: BOSS, userName: 'employee', gender: 'MALE' }, lines: [] }), 'worker').number;
  must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Carl Contractor (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Contractor', employmentType: 'CONTRACT', joiningDate: '2026-01-05', contractEnd: D(14), agency: 'Demo Agency', siteAccess: 'GRANTED', manager: BOSS }, lines: [] }), 'contractor');
  must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Dora Departed (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Contractor', employmentType: 'CONTINGENT', joiningDate: '2026-01-05', contractEnd: D(-30), agency: 'Demo Agency', siteAccess: 'GRANTED', manager: BOSS }, lines: [] }), 'ended contractor');
  G1 = must(await api('/api/hcm/docs/GOAL', 'POST', { header: { level: 'COMPANY', title: 'Grow revenue (e2e demo)', cycle: '2026', weight: 100 }, lines: [] }), 'g1').number;
  must(await api(`/api/hcm/docs/GOAL/${G1}/actions/activate`, 'POST', { params: {} }), 'activate g1');
  G2 = must(await api('/api/hcm/docs/GOAL', 'POST', { header: { level: 'INDIVIDUAL', employee: WORKER, title: 'Close five deals (e2e demo)', cycle: '2026', parentGoal: G1, weight: 100 }, lines: [] }), 'g2').number;
  must(await api(`/api/hcm/docs/GOAL/${G2}/actions/activate`, 'POST', { params: {} }), 'activate g2');
  must(await api('/api/hcm/docs/CHECKIN', 'POST', { header: { goal: G2, checkinDate: '2026-11-19', progress: 40, confidence: 'ON_TRACK' }, lines: [] }), 'checkin');
  must(await api('/api/config/reference/hcm/COMPLIANCE_RULE', 'POST', { code: 'E2E-SAFETY', active: true, fields: { name: 'Everyone takes safety (e2e demo)', course: 'SAFETY', dueDays: 30, warnDays: 30 } }), 'rule');
  SV = must(await api('/api/hcm/docs/SURVEY', 'POST', { header: { title: 'Pulse (e2e demo)', anonymous: true }, lines: [{ question: 'I would recommend this team', qtype: 'RATING' }, { question: 'What should we change?', qtype: 'TEXT' }] }), 'survey').number;
  must(await api(`/api/hcm/docs/SURVEY/${SV}/actions/open`, 'POST', { params: {} }), 'open survey');
});

await step('goal alignment page shows the company goal with its aligned individual goal and weighted progress', async () => {
  await go('/hcm/goaltree');
  const t = page.getByRole('table', { name: 'Goal tree' });
  await t.waitFor();
  const rows = await text(t);
  expect(rows.includes('Grow revenue') && rows.includes('Close five deals'), rows);
  expect(/Close five deals \(e2e demo\) INDIVIDUAL \S* 40/.test(rows) || rows.includes(' 40'), 'progress 40 expected: ' + rows);
});

await step('compliance: assign by rule creates the enrolment and the status table lists each employee as assigned', async () => {
  await go('/hcm/compliance');
  await action('Assign by rule');
  await page.getByRole('status').filter({ hasText: 'new enrolment' }).waitFor();
  await page.locator('.content input[aria-label="Course"]').fill('SAFETY');
  const t = page.getByRole('table', { name: 'Compliance status' });
  await t.waitFor();
  const s = await text(t);
  expect(s.includes('Eli Employee') && s.includes('ASSIGNED'), s);
});

await step('contract workers: the page lists the contractor with the access that must be withdrawn', async () => {
  await go('/hcm/contracts');
  await page.locator('.content input').first().fill('30');
  const t = page.getByRole('table', { name: 'Contract expiry' });
  await t.waitFor();
  const s = await text(t);
  expect(s.includes('Carl Contractor') && /Dora Departed.* Yes/.test(s) && !/Carl Contractor.* Yes/.test(s), s);
});

await step('analytics, planning, succession, org chart and 9-box pages load without error', async () => {
  await go('/hcm/analytics');
  await page.getByRole('table', { name: 'By employment type' }).waitFor();
  expect((await text(page.getByLabel('Key figures'))).toLowerCase().includes('headcount'), 'key figures');
  expect(await page.getByRole('table', { name: 'Diversity by gender' }).count() === 1, 'admin holds the restricted diversity permission');
  await go('/hcm/planning'); await page.getByRole('heading', { name: 'Workforce planning' }).waitFor();
  await go('/hcm/successionview'); await page.getByRole('heading', { name: 'Succession coverage' }).waitFor();
  await go('/hcm/orgchart'); await page.getByRole('table', { name: 'Reporting line' }).waitFor();
  await go('/hcm/ninebox'); await page.getByRole('heading', { name: 'Calibration 9-box' }).waitFor();
});
await logout();

await login('employee', DEMO_PW);
await step('employee: my space shows own profile and balance; the person can request leave but sees no other employee data', async () => {
  await go('/hcm/me');
  const p = page.getByLabel('My profile').first();
  await p.waitFor();
  expect((await text(p)).includes('Eli Employee'), 'own name');
  const b = page.getByRole('table', { name: 'My leave balance' });
  await b.waitFor();
  expect((await text(b)).includes('Annual'), 'balance rows');
  const r = must(await api('/api/hcm/docs/LEAVEREQUEST', 'POST', { header: { employee: WORKER, leaveType: 'ANNUAL', fromDate: M(0), toDate: M(1) }, lines: [] }), 'leave');
  must(await api(`/api/hcm/docs/LEAVEREQUEST/${r.number}/actions/submit`, 'POST', { params: {} }), 'submit');
  const boss = await api(`/api/hcm/docs/EMPLOYEE/${BOSS}`);
  expect(boss.status === 200 && boss.body.data.gender === undefined, 'colleague gender must be redacted without hcm.diversity.read');
  const mine = await api(`/api/hcm/docs/EMPLOYEE/${WORKER}`);
  expect(mine.status === 200 && mine.body.data.gender === 'MALE', 'own record keeps the gender');
  const others = await api('/api/hcm/docs/LEAVEREQUEST');
  expect(others.status === 200 && others.body.every((l) => l.data.employee === WORKER), 'only own leave is listed');
});
await step('employee: answers the survey and cannot see its results', async () => {
  await go('/hcm/survey/' + SV);
  const form = page.getByRole('form', { name: 'Survey answers' });
  await form.waitFor();
  await form.locator('select').first().selectOption('4');
  await form.locator('textarea').first().fill('More focus time, great team');
  await form.getByRole('button', { name: 'Submit answers' }).click();
  await page.getByText('Thank you').waitFor();
  const res = await api(`/api/hcm/surveys/${SV}/results`);
  expect(res.status === 403, 'results need hcm.survey.results, got ' + res.status);
});
await logout();

await login('manager', DEMO_PW);
await step('manager: the inbox holds the leave request of the team member; approving it clears the inbox row', async () => {
  await go('/hcm/me');
  const inbox = page.getByRole('table', { name: 'Inbox' });
  await inbox.waitFor();
  expect((await text(inbox)).includes('Leave to decide'), await text(inbox));
  await inbox.getByRole('button', { name: 'Approve' }).first().click();
  await page.getByText(/approve\./).first().waitFor();
  await page.waitForFunction(() => !document.querySelector('table[aria-label="Inbox"]')?.innerText.includes('Leave to decide'));
  const team = page.getByRole('table', { name: 'My team' });
  expect((await text(team)).includes('Eli Employee'), 'team table');
});
await step('manager: the team member leave balance now shows the approved days', async () => {
  await go('/hcm/employee/' + WORKER);
  const t = page.getByRole('table', { name: 'Leave balance' });
  await t.waitFor();
  expect(/Annual.* 2 /.test(await text(t)), await text(t));
});
await step('manager: restricted diversity analytics are not offered', async () => {
  const r = await api('/api/hcm/analytics/workforce?company=1000');
  expect(r.status === 403 || (r.status === 200 && r.body.diversityByGender === undefined), 'diversity must not be offered, got ' + r.status);
});
await logout();

await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
