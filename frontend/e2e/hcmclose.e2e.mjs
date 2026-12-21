// Browser end-to-end of the HCM close-out: career-path graph (HCM-018), compliance expiry alerts as tasks (HCM-020), leave accrual columns and the team leave calendar (HCM-022),
// workforce charts (HCM-026), self-service contact edit and a phone-sized layout (HCM-004), interview calendar invitation and hiring-team summary (HCM-007). Demo data.
//   BASE=http://127.0.0.1:19400 PLAYWRIGHT_MODULE=/opt/npm-tools/node_modules/playwright PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers node hcmclose.e2e.mjs      (restart the harness first)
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
const ctx = await browser.newContext({ viewport: { width: 1360, height: 1000 }, acceptDownloads: true });
const page = await ctx.newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[01349]|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(10000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-hcmclose-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };
async function login(u, p) {
  await page.evaluate(() => sessionStorage.clear()).catch(() => {});
  await page.goto(BASE + '/#/login'); await page.reload();
  await page.getByLabel('Username').fill(u); await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();
}
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { expect(r.status >= 200 && r.status < 300, `${what}: HTTP ${r.status} ${JSON.stringify(r.body)?.slice(0, 300)}`); return r.body; };
const doc = async (kind, header, lines = []) => must(await api(`/api/hcm/docs/${kind}`, 'POST', { header, lines }), `create ${kind}`);
const act = async (kind, no, action, params = {}) => must(await api(`/api/hcm/docs/${kind}/${no}/actions/${action}`, 'POST', { params }), `${kind} ${action}`);
const ref = async (kind, code, fields) => must(await api(`/api/config/reference/hcm/${kind}`, 'POST', { code, active: true, fields }), `ref ${kind}`);
const iso = (d) => d.toISOString().slice(0, 10);
const inDays = (n) => iso(new Date(Date.now() + n * 86400000));
let BOSS, WORKER, P1, P2, P3, LR, REQ, APP, IV;

await login('admin', ADMIN_PW);
await step('setup: manager and employee linked to their logins, three positions on a career path with requirements, a certification rule', async () => {
  BOSS = (await doc('EMPLOYEE', { name: 'Mia Manager (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Team lead', employmentType: 'PERMANENT', joiningDate: '2024-01-15', userName: 'manager' })).number;
  P1 = (await doc('POSITION', { title: 'Analyst (e2e demo)', companyCode: '1000', costCentre: 'CC1000', headcount: 5, jobFamily: 'Consulting' })).number;
  P2 = (await doc('POSITION', { title: 'Senior analyst (e2e demo)', companyCode: '1000', costCentre: 'CC1000', headcount: 3, jobFamily: 'Consulting' })).number;
  P3 = (await doc('POSITION', { title: 'Lead analyst (e2e demo)', companyCode: '1000', costCentre: 'CC1000', headcount: 1, jobFamily: 'Consulting' })).number;
  for (const [n, nx, title, hc] of [[P1, P2, 'Analyst (e2e demo)', 5], [P2, P3, 'Senior analyst (e2e demo)', 3]]) {
    const cur = must(await api(`/api/hcm/docs/POSITION/${n}`), 'position');
    must(await api(`/api/hcm/docs/POSITION/${n}`, 'PUT', { header: { title, companyCode: '1000', costCentre: 'CC1000', headcount: hc, jobFamily: 'Consulting', nextPositions: nx }, lines: [], version: cur.version }), 'career path');
  }
  WORKER = (await doc('EMPLOYEE', { name: 'Eli Employee (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Analyst', employmentType: 'PERMANENT', joiningDate: '2025-03-01', manager: BOSS, userName: 'employee', positionCode: P1 })).number;
  await ref('COMPETENCY', 'E2E-FI', { name: 'SAP Finance (e2e demo)' });
  await ref('COMPETENCY', 'E2E-LEAD', { name: 'Leadership (e2e demo)' });
  await ref('ROLE_COMPETENCY', 'E2E-SEN', { name: 'Senior needs FI 3', positionCode: P2, competency: 'E2E-FI', requiredLevel: 3 });
  await ref('ROLE_COMPETENCY', 'E2E-LEA1', { name: 'Lead needs FI 4', positionCode: P3, competency: 'E2E-FI', requiredLevel: 4 });
  await ref('ROLE_COMPETENCY', 'E2E-LEA2', { name: 'Lead needs leadership 3', positionCode: P3, competency: 'E2E-LEAD', requiredLevel: 3 });
  must(await api('/api/hcm/docs/CASSESS', 'POST', { header: { employee: WORKER, competency: 'E2E-FI', level: 3, assessedOn: inDays(-3), source: 'MANAGER' }, lines: [] }), 'assessment');
  await ref('COURSE', 'E2ECERT', { name: 'Safety certificate (e2e demo)', delivery: 'SELF_PACED', validityMonths: 12 });
  await ref('COMPLIANCE_RULE', 'E2E-CERT', { name: 'Everyone holds the safety certificate (e2e demo)', course: 'E2ECERT', dueDays: 30, warnDays: 400 });
  const enr = await doc('ENROLMENT', { employee: WORKER, course: 'E2ECERT' });
  await act('ENROLMENT', enr.number, 'complete', { completedOn: inDays(-2) });
});

await step('career path: the graph shows the current position, each step with the gap to it, and the moves between them', async () => {
  await go('/hcm/careerpath');
  await page.getByLabel('Career path employee').fill(WORKER);
  await page.getByRole('button', { name: 'Show career path' }).click();
  const g = page.getByRole('img', { name: 'Career path graph' });
  await g.waitFor();
  expect(await g.locator('[data-node]').count() === 3, 'three positions');
  expect(await g.locator('[data-edge]').count() === 2, 'two moves');
  const t = await text(page.getByRole('table', { name: 'Career path steps' }));
  expect(t.includes(P2) && /Senior analyst.* 1 1 0 0/.test(t), 'FI 3 held: no gap for the senior step: ' + t);
  expect(/Lead analyst.* 2 2 2 4/.test(t), 'the lead step misses FI by 1 and leadership by 3: ' + t);
  const gt = (await g.textContent()).replace(/\s+/g, ' ');
  expect(gt.includes('Ready: no gaps') && gt.includes('2 gap(s), 4 level(s) missing'), 'readiness is written on the nodes: ' + gt);
});

await step('compliance: the sweep raises one task for the expiring certification, a second run raises none', async () => {
  await go('/hcm/compliance');
  await page.getByRole('button', { name: 'Assign by rule and raise expiry alerts' }).click();
  const r = page.getByRole('status', { name: 'Sweep result' });
  await r.waitFor();
  expect((await text(r)).startsWith('1 new task(s)'), await text(r));
  await page.getByRole('button', { name: 'Assign by rule and raise expiry alerts' }).click();
  await page.getByRole('status', { name: 'Sweep result' }).filter({ hasText: '0 new task(s)' }).waitFor();
  expect((await text(page.getByRole('status', { name: 'Sweep result' }))).includes('none: no e-mail or push channel is connected'), 'honest about the external channel');
});

await step('workforce analytics: the charts show the headcount with one bar per group', async () => {
  await go('/hcm/analytics');
  const c = page.getByRole('img', { name: 'Chart: Headcount by cost centre' });
  await c.waitFor();
  expect(await c.getByTestId('bar').count() >= 1, 'bars drawn');
  expect(await page.getByRole('img', { name: /^Chart:/ }).count() === 3, 'three charts');
  expect((await text(page.getByRole('table', { name: 'By cost centre' }))).includes('CC1000'), 'the table stays next to the chart');
});

await login('manager', DEMO_PW);
await step('recruiting (manager): raises and submits a requisition for the open position', async () => {
  REQ = (await doc('REQUISITION', { title: 'Analyst (e2e demo)', companyCode: '1000', costCentre: 'CC1000', positionCode: P1, openings: 1, hiringManager: BOSS, employmentType: 'PERMANENT' })).number;
  await act('REQUISITION', REQ, 'submit');
});
await login('admin', ADMIN_PW);
await step('recruiting (HR): approves, posts, and sets up an application and an interview', async () => {
  await act('REQUISITION', REQ, 'approve');
  await act('REQUISITION', REQ, 'post', { careerSite: true });
  const cand = await doc('CANDIDATE', { name: 'Candice, Applicant (e2e demo)', email: 'candice.e2e@example.invalid', source: 'REFERRAL' });
  APP = (await doc('APPLICATION', { candidate: cand.number, requisition: REQ, appliedOn: inDays(0) })).number;
  await act('APPLICATION', APP, 'screen');
  IV = (await doc('INTERVIEW', { application: APP, round: 'Technical', scheduledDate: inDays(7), startTime: '10:00', durationMinutes: 60, interviewer: BOSS, mode: 'VIDEO', location: 'Room 4 (e2e demo)' })).number;
});

await step('interview: the calendar invitation downloads as an .ics file with the slot and the candidate', async () => {
  await go('/hcm/interview/' + IV);
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: /Download calendar invitation/ }).click()]);
  expect(dl.suggestedFilename() === IV + '.ics', dl.suggestedFilename());
  const body = await (await import('node:fs/promises')).readFile(await dl.path(), 'utf8');
  expect(body.includes('BEGIN:VEVENT') && body.includes('DTSTART:' + inDays(7).replaceAll('-', '') + 'T100000') && body.includes('Candice\\, Applicant'), body.slice(0, 400));
});

await step('hiring team: the application page shows the hiring-team summary', async () => {
  await go('/hcm/application/' + APP);
  await page.getByRole('heading', { name: new RegExp(APP) }).waitFor();
  await page.getByText(/scorecard/i).first().waitFor();
});

await login('employee', DEMO_PW);
await step('employee: my space shows accrued and carried-over columns; contact data is edited and kept; HR fields are refused', async () => {
  await go('/hcm/me');
  const b = page.getByRole('table', { name: 'My leave balance' });
  await b.waitFor();
  const h = await text(b);
  expect(h.includes('Accrued') && h.includes('Carried over') && h.includes('Annual'), h);
  await page.getByLabel('My phone').fill('+91 98300 11111');
  await page.getByLabel('My emergency contact').fill('Pat (e2e demo) +91 33 4067 0040');
  await page.getByRole('button', { name: 'Save my contact data' }).click();
  await page.getByText('Contact data saved.').waitFor();
  await go('/hcm/me');
  await page.getByLabel('My phone').waitFor();
  expect(await page.getByLabel('My phone').inputValue() === '+91 98300 11111', 'kept');
  await page.getByLabel('My phone').fill('call me');
  await page.getByRole('button', { name: 'Save my contact data' }).click();
  await page.getByText(/phone number can hold digits/).waitFor();
  const r = await api('/api/hcm/self/profile', 'PUT', { position: 'CEO' });
  expect(r.status === 422, 'position is not self-service: ' + r.status);
});

await step('employee: the expiry task is in the inbox', async () => {
  await go('/hcm/me');
  const inbox = page.getByRole('table', { name: 'Inbox' });
  await inbox.waitFor();
  expect((await text(inbox)).includes('Certification expires') && (await text(inbox)).includes('E2ECERT'), await text(inbox));
  LR = must(await api('/api/hcm/docs/LEAVEREQUEST', 'POST', { header: { employee: WORKER, leaveType: 'ANNUAL', fromDate: M(7), toDate: M(9) }, lines: [] }), 'leave').number;
  must(await api(`/api/hcm/docs/LEAVEREQUEST/${LR}/actions/submit`, 'POST', { params: {} }), 'submit');
});

await login('manager', DEMO_PW);
await step('manager on a phone-sized screen: my space does not scroll sideways and the leave is approved from the inbox', async () => {
  await page.setViewportSize({ width: 390, height: 844 });
  await go('/hcm/me');
  const inbox = page.getByRole('table', { name: 'Inbox' });
  await inbox.waitFor();
  const w = await page.evaluate(() => ({ sw: document.documentElement.scrollWidth, cw: document.documentElement.clientWidth }));
  expect(w.sw <= w.cw + 1, `page scrolls sideways: ${w.sw} > ${w.cw}`);
  const row = inbox.locator('tbody tr').filter({ hasText: LR });
  const btn = row.getByRole('button', { name: 'Approve' });
  expect(await btn.isVisible(), 'the approve button can be reached');
  await btn.scrollIntoViewIfNeeded();
  const box = await btn.boundingBox();
  expect(box && box.x >= 0 && box.x + box.width <= 390 + 1, 'the approve button lies inside the screen: ' + JSON.stringify(box));
  await btn.click();
  await page.getByText(`${LR}: approve.`).waitFor();
  await page.setViewportSize({ width: 1360, height: 1000 });
});

await step('manager: the team leave calendar shows the approved days of the team member and the people away', async () => {
  await go('/hcm/leavecalendar');
  await page.getByLabel('Calendar from').fill(M(0));
  const t = page.getByRole('table', { name: 'Leave calendar' });
  await t.waitFor();
  expect((await text(t)).includes('Eli Employee'), await text(t));
  const cell = t.locator(`td[data-day="${M(8)}"]`).first();
  expect((await cell.innerText()).trim() === 'A', 'approved leave is marked A on the second day of the leave');
  expect((await t.locator(`td[data-day="${M(12)}"]`).first().innerText()).trim() === '', 'no mark on a day without leave');
  expect((await text(t.locator('tr').last())).includes('1'), 'one person away is counted');
});

await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`hcmclose e2e: ${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
