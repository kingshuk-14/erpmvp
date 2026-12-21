// Browser end-to-end of projects depth: incoming inspection at goods receipt, certificates, SPC, supplier projects and audit export (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node projects.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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

const actPs = (kind, n, a, params = {}) => act(kind, n, a, params, 'ps');
let CUST, PRJ, PLAN;

await login('admin', ADMIN_PW);

await step('setup: cost centre, a customer, a released project with two leaf elements carrying planned dates', async () => {
  must(await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code: 'CC1000', active: true, fields: { name: 'Projects (e2e demo)', activityRatePerHour: 0, profitCentre: 'PC-1' } }), 'cc');
  CUST = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Project Customer (e2e demo)', country: 'IN', roles: ['CUSTOMER'] }), 'customer').number;
  const wbs = [{ wbs: '1', name: 'Works' }, { wbs: '1.1', name: 'Design', parent: '1', budget: 10000000, start: '2026-10-01', finish: '2026-12-31' }, { wbs: '1.2', name: 'Build', parent: '1', budget: 30000000, start: '2026-11-01', finish: '2027-03-31' }];
  const p = must(await api('/api/ps/docs/PROJECT', 'POST', { header: { name: 'Plant extension (e2e demo)', companyCode: '1000', startDate: '2026-10-01', endDate: '2027-03-31', currency: 'INR', costCentre: 'CC1000', customer: CUST }, lines: wbs }), 'project');
  PRJ = p.number;
  await actPs('PROJECT', PRJ, 'release');
});

await step('earned value: cost and a progress report give CPI, SPI and an estimate at completion on the project page', async () => {
  const d = new Date().toISOString().slice(0, 10);
  must(await api('/api/ps/docs/PSCOST', 'POST', { header: { project: PRJ, wbs: '1.1', companyCode: '1000', postingDate: '2026-11-10', amount: 6000000, currency: 'INR', costElement: 'Subcontract' }, lines: [] }), 'cost');
  must(await api('/api/ps/docs/PSPROGRESS', 'POST', { header: { project: PRJ, asOf: '2026-11-19' }, lines: [{ wbs: '1.1', percentBp: 5000 }, { wbs: '1.2', percentBp: 1000 }] }), 'progress');
  await go('/ps/project/' + PRJ);
  await page.getByLabel('Earned value as of').fill('2026-11-19');
  const t = page.getByRole('table', { name: 'Earned value' });
  await t.waitFor();
  await page.getByRole('status').filter({ hasText: /As of 2026-11-19: CPI/ }).waitFor();
  const txt = await text(t);
  expect(txt.includes('1.1') && txt.includes('0.8333') && txt.includes('0.92') && txt.includes('1,20,000.00'), 'evm table ' + txt);
  await page.screenshot({ path: `${SHOTS}/ps-evm.png`, fullPage: true });
});

await step('billing plan: advance invoiced from the page, a milestone needs its WBS element complete, the stage invoice nets advance recovery and retention', async () => {
  PLAN = must(await api('/api/ps/docs/BILLPLAN', 'POST', { header: { project: PRJ, contractValue: 100000000, advanceBp: 2000, retentionBp: 1000 }, lines: [{ name: 'Design done', percentBp: 3000, wbs: '1.1' }, { name: 'Build done', percentBp: 7000 }] }), 'plan').number;
  await actPs('BILLPLAN', PLAN, 'activate');
  await go('/ps/billplan/' + PLAN);
  await page.getByRole('button', { name: 'Invoice the advance' }).click();
  await page.getByLabel('Invoice the advance parameters').getByRole('button').click();
  await page.getByText(/: done\./).waitFor();
  const refused = await api(`/api/ps/docs/BILLPLAN/${PLAN}/actions/achieve`, 'POST', { params: { line: 1, on: '2026-11-19', evidence: 'Sign-off (e2e demo)' } });
  expect(refused.status === 422, 'milestone refused while the WBS element is only 50 % complete: ' + refused.status);
  must(await api('/api/ps/docs/PSPROGRESS', 'POST', { header: { project: PRJ, asOf: '2026-11-19' }, lines: [{ wbs: '1.1', percentBp: 10000 }] }), 'progress 100');
  await actPs('BILLPLAN', PLAN, 'achieve', { line: 1, on: '2026-11-19', evidence: 'Sign-off (e2e demo)' });
  const after = await actPs('BILLPLAN', PLAN, 'invoice_stage', { line: 1, tax: 0 });
  const l1 = after.data.lines[0];
  expect(l1.recovery === 6000000 && l1.retention === 3000000 && l1.net === 21000000, 'stage numbers ' + JSON.stringify(l1));
  await go('/ps/billplan/' + PLAN);
  await page.reload();
  const t = await text(page.getByRole('table', { name: 'Plan invoices' }));
  expect(t.includes('ADVANCE') && t.includes('STAGE') && t.includes('POSTED'), 'invoices ' + t);
  await go('/sd/projbill');
  await page.getByRole('heading', { name: /Project invoice/i }).first().waitFor();
  await page.screenshot({ path: `${SHOTS}/ps-billing.png`, fullPage: true });
});

await step('change order: approval re-baselines the budget and adds a variation milestone to the plan', async () => {
  const co = must(await api('/api/ps/docs/CHANGEORDER', 'POST', { header: { project: PRJ, title: 'Extra scope (e2e demo)', reason: 'Customer instruction', contractDelta: 5000000, newEndDate: '2027-04-30' }, lines: [{ wbs: '1.2', budgetDelta: 3000000 }] }), 'co');
  const done = await actPs('CHANGEORDER', co.number, 'approve');
  expect(done.status === 'APPROVED', 'status ' + done.status);
  await go('/ps/project/' + PRJ);
  await page.reload();
  await page.getByText('4,30,000.00').first().waitFor();
  const prj = must(await api('/api/ps/docs/PROJECT/' + PRJ), 'project');
  expect(prj.data.baselines.length === 2 && prj.data.endDate === '2027-04-30', 'baselines ' + JSON.stringify(prj.data.baselines));
  const plan = must(await api('/api/ps/docs/BILLPLAN/' + PLAN), 'plan');
  expect(plan.data.lines.length === 3 && plan.data.lines[2].kind === 'VARIATION' && plan.data.contractValue === 105000000, 'variation ' + JSON.stringify(plan.data.lines[2]));
});

await step('stage gates: a configured gate shows on the project page; cost is refused until its review is passed', async () => {
  must(await api('/api/config/reference/ps/STAGE_GATE', 'POST', { code: 'G1', active: true, fields: { name: 'Concept approved (e2e demo)', sequence: 1, criteria: 'Business case signed', blocksCost: true } }), 'gate');
  const refused = await api('/api/ps/docs/PSCOST', 'POST', { header: { project: PRJ, wbs: '1.1', companyCode: '1000', postingDate: '2026-11-11', amount: 100, currency: 'INR', costElement: 'Subcontract' }, lines: [] });
  expect(refused.status === 422 && JSON.stringify(refused.body).includes('G1'), 'cost refused: ' + refused.status);
  const rv = must(await api('/api/ps/docs/GATEREVIEW', 'POST', { header: { project: PRJ, gate: 'G1' }, lines: [] }), 'review');
  expect(rv.data.lines.length === 1, 'criteria copied');
  must(await api('/api/ps/docs/GATEREVIEW/' + rv.number, 'PUT', { header: { project: PRJ, gate: 'G1' }, lines: [{ criterion: 'Business case signed', met: 'YES', evidence: 'BC-1' }], version: rv.version }), 'meet');
  await actPs('GATEREVIEW', rv.number, 'pass');
  await go('/ps/project/' + PRJ);
  await page.reload();
  const t = await text(page.getByRole('table', { name: 'Stage gates' }));
  expect(t.includes('G1') && t.includes('PASSED'), 'gates ' + t);
  must(await api('/api/ps/docs/PSCOST', 'POST', { header: { project: PRJ, wbs: '1.1', companyCode: '1000', postingDate: '2026-11-11', amount: 100, currency: 'INR', costElement: 'Subcontract' }, lines: [] }), 'cost after the gate');
});

await step('portfolio: the projects roll up with health and group subtotals; a row opens the project', async () => {
  const p2 = must(await api('/api/ps/docs/PROJECT', 'POST', { header: { name: 'Warehouse (e2e demo)', companyCode: '1000', startDate: '2026-10-01', endDate: '2027-03-31', currency: 'INR', costCentre: 'CC1000', site: 'Pune', manager: 'R. Rao (demo)' }, lines: [{ wbs: '1', name: 'Shell', budget: 20000000 }] }), 'project 2');
  await actPs('PROJECT', p2.number, 'release');
  await go('/ps/portfolio');
  await page.getByRole('heading', { name: 'Project portfolio' }).waitFor();
  const t = page.getByRole('table', { name: 'Portfolio' });
  await t.waitFor();
  const txt = await text(t);
  expect(txt.includes(PRJ) && txt.includes(p2.number) && txt.includes('Pune'), 'rows ' + txt);
  await page.getByLabel('Group by').selectOption('site');
  const g = await text(page.getByRole('table', { name: 'Groups' }));
  expect(g.includes('Pune') && g.includes('(none)'), 'groups ' + g);
  await page.getByRole('link', { name: PRJ }).click();
  await page.getByRole('table', { name: 'Earned value' }).waitFor();
  await page.screenshot({ path: `${SHOTS}/ps-portfolio.png`, fullPage: true });
});

await step('a project template is cloned from its screen into a project with exact budgets', async () => {
  const lines = [{ kind: 'WBS', id: '1', name: 'Works' }, { kind: 'WBS', id: '1.1', name: 'Design', parent: '1', budgetBp: 3000, startOffset: 0, length: 30 }, { kind: 'WBS', id: '1.2', name: 'Build', parent: '1', budgetBp: 7000, startOffset: 30, length: 60 },
    { kind: 'ACTIVITY', id: 'A10', name: 'Draw', length: 5, wbs: '1.1' }, { kind: 'ACTIVITY', id: 'A20', name: 'Erect', length: 10, wbs: '1.2', preds: 'A10 FS+1' }];
  const t = must(await api('/api/ps/docs/PSTEMPLATE', 'POST', { header: { name: 'Plant extension template (e2e demo)', industry: 'construction' }, lines }), 'template');
  await go('/ps/pstemplate/' + t.number);
  await page.getByText('Create a project from this template').waitFor();
  await page.getByLabel('New project name').fill('Line 7 (e2e demo)');
  await page.getByLabel('New project cost centre').fill('CC1000');
  await page.getByLabel('New project start date').fill('2027-01-04');
  await page.getByLabel('New project budget').fill('10000000');
  await page.getByRole('button', { name: 'Create project' }).click();
  await page.waitForURL(/#\/ps\/project\/PJ/);
  const num = page.url().split('/').pop();
  const p = must(await api('/api/ps/docs/PROJECT/' + num), 'project');
  const all = p.data?.lines ?? p.lines ?? p.data?.wbs ?? [];
  const leaf = all.filter((l) => l.wbs === '1.1' || l.wbs === '1.2').map((l) => Number(l.budget));
  expect(leaf.length === 2 && leaf.reduce((a, b) => a + b, 0) === 10000000, 'budgets sum to the total ' + JSON.stringify(leaf) + JSON.stringify(p).slice(0, 400));
  await page.screenshot({ path: `${SHOTS}/ps-template-project.png`, fullPage: true });
});

await step('wave 5: the project page reconciles its bookings with Controlling; the budget is shown per cost centre', async () => {
  await go('/ps/project/' + PRJ);
  await page.getByText(/booking\(s\) are in Controlling at their own amount/).waitFor();
  const rc = must(await api(`/api/ps/projects/${PRJ}/reconciliation`), 'reconciliation');
  expect(rc.reconciled === true && rc.bookingsChecked >= 1 && rc.psTotal === rc.controllingTotal, JSON.stringify(rc).slice(0, 300));
  await go('/ps/cost-centres');
  const t = await text(page.getByRole('table', { name: 'Cost centres' }));
  expect(t.includes('CC1000') && t.includes(PRJ), t);
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\nprojects e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
