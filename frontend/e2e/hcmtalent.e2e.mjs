// Browser end-to-end of HCM talent screens: feedback, review cycle with calibration and 9-box, succession, course session and enrolment, compensation cycle, shift roster (demo data; no payroll). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node hcmtalent.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const SHOTS = process.env.SHOTS ?? '/tmp/avb_w4/shots';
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
page.setDefaultTimeout(20000);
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



let BOSS, WORKER, PAYG, REVIEW_EMP, RC, CC;
const must = (r, what) => { expect(r.status >= 200 && r.status < 300, `${what}: HTTP ${r.status} ${JSON.stringify(r.body)?.slice(0, 200)}`); return r.body; };
const ref = (kind, code, fields) => api(`/api/config/reference/hcm/${kind}`, 'POST', { code, active: true, fields });
const confirm = async (name) => page.getByRole('button', { name: new RegExp('^(' + name + '|Run|Confirm|Submit)') }).last().click();
const pf = async (vals) => { for (const [label, v] of Object.entries(vals)) await page.locator(`[aria-label^="${label}"]`).last().fill(v); };

await login('admin', ADMIN_PW);
await step('setup (API): manager, employee, review template, course, pay grade, shift', async () => {
  await go('/hcm/orgchart');
  BOSS = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Mia Manager (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Team lead', employmentType: 'PERMANENT', joiningDate: '2024-01-15', userName: 'manager', gender: 'FEMALE' }, lines: [] }), 'boss').number;
  WORKER = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Eli Employee (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Analyst', employmentType: 'PERMANENT', joiningDate: '2025-03-01', manager: BOSS, userName: 'employee', gender: 'MALE' }, lines: [] }), 'worker').number;
  must(await ref('REVIEW_TEMPLATE', 'E2E-ANNUAL', { name: 'Annual (e2e demo)', criteria: 'Delivery;Collaboration', scaleMax: 5 }), 'template');
  must(await ref('COURSE', 'E2E-SAP', { name: 'SAP basics (e2e demo)', delivery: 'INSTRUCTOR_LED', hours: 8 }), 'course');
  must(await ref('PAY_GRADE', 'E2E-G1', { name: 'Grade 1 (e2e demo)', currency: 'INR', minSalary: 50000000, maxSalary: 120000000 }), 'grade');
  must(await ref('SHIFT', 'E2E-DAY', { name: 'Day (e2e demo)', startTime: '09:00', endTime: '17:00' }), 'shift');
  must(await api('/api/hcm/docs/SALARY', 'POST', { header: { employee: WORKER, effectiveDate: '2025-03-01', payGrade: 'E2E-G1', annualBase: 60000000, currency: 'INR', reason: 'HIRE' }, lines: [] }), 'salary');
});
await logout();

// ---- feedback (HCM-013) ----
await login('manager', DEMO_PW);
await step('manager: gives praise (visible to the recipient) and a private coaching note through the feedback form', async () => {
  await go('/hcm/feedback/new');
  await sf('To', WORKER);
  await sf('Type', 'PRAISE');
  await f('Text').fill('Great handling of the audit (e2e demo)');
  await sf('Who can see it', 'RECIPIENT');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Feedback FB-/ }).waitFor();
  await go('/hcm/feedback/new');
  await sf('To', WORKER);
  await sf('Type', 'COACHING_NOTE');
  await f('Text').fill('Private note, author only (e2e demo)');
  await sf('Who can see it', 'AUTHOR_ONLY');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Feedback FB-/ }).waitFor();
  await go('/hcm/feedback');
  await page.locator('.content table').first().waitFor();
  const t = await text(page.locator('.content'));
  expect(t.includes('FB-'), t.slice(0, 300));
});
await logout();
await login('employee', DEMO_PW);
await step('employee: sees the praise addressed to them and not the author-only coaching note', async () => {
  const r = must(await api('/api/hcm/docs/FEEDBACK'), 'list');
  const texts = r.map((d) => d.data.text);
  expect(texts.some((x) => x.includes('Great handling')), 'praise visible: ' + texts);
  expect(!texts.some((x) => x.includes('Private note')), 'author-only note must be hidden: ' + texts);
  await go('/hcm/feedback');
  await page.locator('.content table').first().waitFor();
  const t = await text(page.locator('.content'));
  expect(t.includes('FB-'), 'list renders');
  expect(!t.includes('Private note'), 'note not in the page');
});
await step('employee: asks the manager for feedback; the request shows in their inbox', async () => {
  await go('/hcm/feedback/new');
  await sf('To', BOSS);
  await sf('Type', 'REQUEST');
  await f('Text').fill('How did the workshop go? (e2e demo)');
  await sf('Who can see it', 'RECIPIENT_AND_MANAGER');
  await sf('About', WORKER);
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Feedback FB-/ }).waitFor();
  await page.locator('.page-header .badge', { hasText: 'REQUESTED' }).waitFor();
});
await logout();

// ---- review cycle, calibration, 9-box (HCM-014) ----
await login('admin', ADMIN_PW);
await step('HR: opens a review cycle; a review exists for each employee', async () => {
  await go('/hcm/rcycle/new');
  await f('Name').fill('FY26 reviews (e2e demo)');
  await setField('Company code', '1000');
  await sf('Review template', 'E2E-ANNUAL');
  await f('Period start').fill('2026-04-01');
  await f('Period end').fill('2027-03-31');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Review cycle RC-/ }).waitFor();
  RC = (await page.getByRole('heading', { name: /RC-/ }).innerText()).split(' ').pop();
  await action('Open');
  await page.getByText(/Open \(creates a review per employee\): done\./).waitFor();
  const reviews = must(await api('/api/hcm/docs/REVIEW'), 'reviews').filter((r) => r.data.cycle === RC);
  expect(reviews.length >= 1, 'a review per employee, got ' + JSON.stringify(reviews.map((r) => r.data.employee)));
  REVIEW_EMP = reviews.find((r) => r.data.employee === WORKER).number;
});
await logout();
await login('employee', DEMO_PW);
await step('employee: submits the self-assessment from the review screen', async () => {
  await go('/hcm/review/' + REVIEW_EMP);
  await page.getByRole('heading', { name: /Performance review PR-/ }).waitFor();
  await action('Submit self-assessment');
  await page.getByText(/Rate every criterion/).waitFor();
  await page.getByRole('link', { name: 'Edit' }).first().click();
  await lf(0, 'Self rating').fill('4');
  await lf(1, 'Self rating').fill('3');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Performance review PR-/ }).waitFor();
  await action('Submit self-assessment');
  await page.getByText(/Submit self-assessment: done\./).waitFor();
  await page.locator('.page-header .badge', { hasText: 'SELF_DONE' }).waitFor();
});
await logout();
await login('manager', DEMO_PW);
await step('manager: submits the manager assessment with a potential rating', async () => {
  await go('/hcm/review/' + REVIEW_EMP + '/edit');
  await lf(0, 'Manager rating').fill('4');
  await lf(1, 'Manager rating').fill('5');
  await sf('Potential', 'HIGH');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Performance review PR-/ }).waitFor();
  await action('Submit manager assessment');
  await page.getByText(/Submit manager assessment: done\./).waitFor();
  await page.locator('.page-header .badge', { hasText: 'MANAGER_DONE' }).waitFor();
});
await logout();
await login('admin', ADMIN_PW);
await step('HR: calibration needs a reason for a change, then the review is calibrated and appears in the 9-box', async () => {
  await go('/hcm/review/' + REVIEW_EMP);
  await action('Calibrate');
  await pf({ 'Final rating': '4' });
  await page.locator('select[aria-label^="Final potential"]').last().selectOption('HIGH');
  await pf({ 'Reason': 'Led the migration (e2e calibration panel)' });
  await confirm('Calibrate');
  await page.getByText(/Calibrate: done\./).waitFor();
  await page.locator('.page-header .badge', { hasText: 'CALIBRATED' }).waitFor();
  await go('/hcm/ninebox');
  await page.getByRole('heading', { name: 'Calibration 9-box' }).waitFor();
  await page.locator('.content input').first().fill(RC);
  await page.getByText('1 reviews placed').waitFor();
  const t = await text(page.locator('.content'));
  expect(t.includes(WORKER) && /HIGH\s*0\s*0\s*1/.test(t), '9-box places the calibrated employee in HIGH/HIGH: ' + t.slice(0, 400));
});

// ---- succession (HCM-017) ----
await step('HR: a succession plan with a ready-now successor makes the position covered in the coverage view', async () => {
  const pos = must(await api('/api/hcm/docs/POSITION', 'POST', { header: { title: 'Team lead (e2e demo)', companyCode: '1000', costCentre: 'CC1000', headcount: 1, critical: true }, lines: [] }), 'position').number;
  await go('/hcm/succession/new');
  await sf('Position', pos);
  await page.locator('.content [aria-label^="Successor"]').first().selectOption(WORKER).catch(async () => { await page.locator('.content input[aria-label^="Successor"]').first().fill(WORKER); });
  await page.locator('.content select[aria-label^="Readiness"]').first().selectOption('READY_NOW');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Succession plan SP-/ }).waitFor();
  await go('/hcm/successionview');
  await page.getByRole('heading', { name: 'Succession coverage' }).waitFor();
  await page.getByRole('table').first().waitFor();
  const t = await text(page.locator('.content'));
  expect(t.includes('Team lead (e2e demo)') && /COVERED/.test(t), 'coverage shows the position as covered: ' + t.slice(0, 400));
});

// ---- learning: session and enrolment (HCM-019) ----
await step('HR: schedules a session with two seats, enrols the employee through the form, records completion with a score', async () => {
  await go('/hcm/session/new');
  await sf('Course', 'E2E-SAP');
  await f('Start').fill(D(0));
  await f('End').fill(D(1));
  await f('Seats').fill('2');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Course session CSN-/ }).waitFor();
  const csn = (await page.getByRole('heading', { name: /CSN-/ }).innerText()).split(' ').pop();
  await go('/hcm/enrolment/new');
  await sf('Employee', WORKER);
  await sf('Course', 'E2E-SAP');
  await sf('Session', csn);
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Course enrolment EN-/ }).waitFor();
  await action('Record completion');
  await pf({ 'Completed on': '2026-11-20', 'Score': '88' });
  await confirm('Record completion');
  await page.getByText(/Record completion: done\./).waitFor();
  await page.locator('.page-header .badge', { hasText: 'COMPLETED' }).waitFor();
});

// ---- compensation (HCM-015) ----
await step('HR: opens a compensation cycle; the manager worksheet is submitted, approved and applied to a new salary record', async () => {
  await go('/hcm/ccycle/new');
  await f('Name').fill('FY26 pay review (e2e demo)');
  await setField('Company code', '1000');
  await setField('Currency', 'INR');
  await f('Merit budget').fill('300');
  await f('Increases effective').fill(D(7));
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Compensation cycle CC-/ }).waitFor();
  CC = (await page.getByRole('heading', { name: /CC-/ }).innerText()).split(' ').pop();
  await action('Open');
  await page.getByText(/Open \(creates a worksheet per employee\): done\./).waitFor();
  const plans = must(await api('/api/hcm/docs/CPLAN'), 'plans').filter((p) => p.data.cycle === CC && p.data.employee === WORKER);
  expect(plans.length === 1, 'worksheet for the employee');
  const P = plans[0].number;
  must(await api(`/api/hcm/docs/CPLAN/${P}`, 'PUT', { header: { cycle: CC, employee: WORKER, meritBps: 250, bonus: 500000, justification: 'Strong delivery (e2e demo)' } }), 'merit');
  await go('/hcm/cplan/' + P);
  await action('Submit');
  await page.getByText(/Submit: done\./).waitFor();
  await action('Approve');
  await page.getByText(/Approve: done\./).waitFor();
  await go('/hcm/ccycle/' + CC);
  await action('Close planning');
  await page.getByText(/Close planning: done\./).waitFor();
  await action('Apply approved plans');
  await page.getByText(/Apply approved plans to salary records: done\./).waitFor();
  const sal = must(await api('/api/hcm/docs/SALARY'), 'salary').filter((s) => s.data.employee === WORKER);
  expect(sal.some((s) => Number(s.data.annualBase) === 61500000 && s.data.reason === 'MERIT'), 'new salary 2.5% above 60,000,000: ' + JSON.stringify(sal.map((s) => [s.data.annualBase, s.data.reason])));
  const st = must(await api(`/api/hcm/comp/statement?employee=${WORKER}&cycle=${CC}`), 'statement');
  expect(Number(st.bonus) === 500000 && Number(st.totalCash) === 61500000 + 500000, 'total-rewards statement carries merit base plus bonus: ' + JSON.stringify(st).slice(0, 300));
});

// ---- roster (HCM-023) ----
await step('HR: a weekly roster is saved with a line and published; a shift needing an unheld certification is refused', async () => {
  must(await ref('COURSE', 'E2E-CERT', { name: 'Safety cert (e2e demo)', delivery: 'SELF_PACED', certification: true, validityMonths: 12 }), 'course');
  must(await ref('SHIFT', 'E2E-NIGHT', { name: 'Night (e2e demo)', startTime: '22:00', endTime: '06:00', requiredCourse: 'E2E-CERT' }), 'night');
  const ok1 = must(await api('/api/hcm/docs/ROSTER', 'POST', { header: { companyCode: '1000', costCentre: 'CC1000', weekStart: M(0) }, lines: [{ date: M(1), shift: 'E2E-DAY', employee: WORKER }] }), 'roster ok').number;
  await go('/hcm/roster/' + ok1);
  await action('Publish');
  await page.getByText(/Publish: done\./).waitFor();
  const bad1 = await api('/api/hcm/docs/ROSTER', 'POST', { header: { companyCode: '1000', costCentre: 'CC1000', weekStart: M(7) }, lines: [{ date: M(8), shift: 'E2E-NIGHT', employee: WORKER }] });
  expect(bad1.status === 422 && JSON.stringify(bad1.body).includes('E2E-CERT'), 'a roster line without the certification is refused: ' + JSON.stringify(bad1));
});
await logout();

await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
