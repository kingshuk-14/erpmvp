// Browser end-to-end of the PS activity network screens (PS-001/005/008/009): network list and detail, Gantt, critical path, risk simulation, resource loading and levelling, schedule import and export (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node networks.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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


let PRJ, NW, NW2;
const must2 = must;
await login('admin', ADMIN_PW);

await step('setup: resource, project with a leaf WBS, a network with durations and a resource', async () => {
  must(await api('/api/config/reference/ps/PS_RESOURCE', 'POST', { code: 'WELDER', active: true, fields: { name: 'Welding crew (e2e demo)', capacityPerDay: 2 } }), 'resource');
  must(await api('/api/config/reference/co/CC_ASSIGNMENT', 'POST', { code: 'CC1000', active: true, fields: { name: 'Projects (e2e demo)', activityRatePerHour: 0, profitCentre: 'PC-1' } }), 'cc');
  const p = must(await api('/api/ps/docs/PROJECT', 'POST', { header: { name: 'Network project (e2e demo)', companyCode: '1000', startDate: '2026-11-30', endDate: '2027-03-31', currency: 'INR', costCentre: 'CC1000' }, lines: [{ wbs: '1', name: 'Works' }, { wbs: '1.1', name: 'Design', parent: '1', budget: 1000000, start: '2026-11-30', finish: '2027-03-31' }] }), 'project');
  PRJ = p.number;
  must(await api(`/api/ps/docs/PROJECT/${PRJ}/actions/release`, 'POST', { params: {} }), 'release');
  const lines = [
    { id: 'A10', name: 'Design', wbs: '1.1', duration: 5, optimistic: 4, pessimistic: 8 },
    { id: 'A20', name: 'Procure', duration: 10, preds: 'A10 FS', optimistic: 8, pessimistic: 16, resource: 'WELDER', units: 2 },
    { id: 'A30', name: 'Civil works', duration: 8, preds: 'A10 FS', optimistic: 7, pessimistic: 10 },
    { id: 'A40', name: 'Install', duration: 6, preds: 'A20 FS, A30 FS', optimistic: 5, pessimistic: 9 },
    { id: 'A50', name: 'Handover', duration: 0, preds: 'A40 FS' },
  ];
  NW = must(await api('/api/ps/docs/PSNETWORK', 'POST', { header: { project: PRJ, name: 'Main network (e2e demo)', companyCode: '1000', startDate: '2026-11-30' }, lines }), 'network').number;
});

await step('network list and the create form are reachable from the module navigation', async () => {
  await go('/ps/psnetwork');
  await page.getByRole('link', { name: NW }).waitFor();
  expect(await page.getByRole('link', { name: 'Activity networks', exact: true }).count() === 1, 'nav entry');
  await go('/ps/psnetwork/new');
  await page.getByText('Activity ID').first().waitFor();
});

await step('detail: schedule summary, critical path and Gantt chart with red critical bars', async () => {
  await go(`/ps/psnetwork/${NW}`);
  await page.getByTestId('schedule-summary').waitFor();
  const cp = await text(page.getByTestId('critical-path'));
  const api1 = must(await api(`/api/ps/networks/${NW}/schedule`), 'schedule');
  expect(cp.includes(api1.criticalPath.join(' → ')), 'path text ' + cp);
  expect(api1.criticalPath.join(',') === 'A10,A20,A40,A50', 'chain ' + api1.criticalPath);
  const g = page.getByTestId('gantt');
  await g.waitFor();
  expect(await g.locator('[data-activity]').count() === 5, 'five bars');
  expect(await g.locator('[data-activity="A20"]').getAttribute('data-critical') === 'yes', 'A20 critical');
  expect(await g.locator('[data-activity="A30"]').getAttribute('data-critical') === 'no', 'A30 has float');
  expect(await page.getByRole('table', { name: 'Schedule' }).getByRole('row').count() === 6, 'schedule rows');
  await page.screenshot({ path: `${SHOTS}/gantt.png`, fullPage: true });
});

await step('risk simulation: confidence for a target date, histogram, percentiles and criticality', async () => {
  const sch = must(await api(`/api/ps/networks/${NW}/schedule`), 'schedule');
  await page.getByLabel('Target finish date').fill(sch.finish);
  await page.getByLabel('Iterations').fill('1000');
  await page.getByRole('button', { name: 'Run simulation' }).click();
  const c = page.getByTestId('confidence');
  await c.waitFor();
  const ui = await text(c);
  const r = must(await api(`/api/ps/networks/${NW}/risk?iterations=1000&seed=42&target=${sch.finish}`), 'risk');
  expect(ui.includes((r.confidenceBp / 100).toFixed(1) + ' %'), 'confidence ' + ui + ' vs ' + r.confidenceBp);
  expect(r.confidenceBp > 0 && r.confidenceBp <= 10000, 'sane');
  expect(await page.getByTestId('histogram').locator('rect').count() === r.histogram.length, 'bars');
  expect(await page.getByRole('table', { name: 'Percentiles' }).getByRole('row').count() === 6, 'percentiles');
  expect(await page.getByRole('table', { name: 'Criticality index' }).getByRole('row').count() === 6, 'criticality');
});

await step('export: each format downloads content that imports back to the same activities', async () => {
  for (const [fmt, marker] of [['MSPXML', '<Project'], ['P6XER', 'ERMHDR'], ['P6XML', 'APIBusinessObjects']]) {
    await page.getByLabel('Export format').selectOption(fmt);
    const dl = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Export', exact: true }).click();
    await dl;
    const c = await text(page.getByTestId('export-content'));
    expect(c.includes(marker), fmt + ' content marker ' + marker);
    const imp = must(await api(`/api/ps/projects/${PRJ}/network/import`, 'POST', { format: fmt, content: (must(await api(`/api/ps/networks/${NW}/export?format=${fmt}`), 'export')).content }), 'reimport');
    expect(imp.lines.length === 5 && imp.lines.some((l) => l.id === 'A20'), fmt + ' round trip');
  }
});

await step('import page: preview a sample MS Project file, then create a network and open it', async () => {
  const xml = readFileSync(new URL('../../backend/src/test/resources/ps/sample-msp.xml', import.meta.url), 'utf8');
  await go('/ps/network-import');
  await page.getByLabel('Project', { exact: true }).fill(PRJ);
  await page.getByLabel('Schedule file content').fill(xml);
  await page.getByRole('button', { name: 'Preview' }).click();
  await page.getByRole('table', { name: 'Imported activities' }).waitFor();
  expect(await page.getByRole('table', { name: 'Imported activities' }).getByRole('row').count() >= 6, 'rows');
  const before = must(await api('/api/ps/docs/PSNETWORK'), 'list').length;
  await page.getByRole('button', { name: 'Import and create network' }).click();
  await page.getByText(/Network .* created/).first().waitFor();
  const after = must(await api('/api/ps/docs/PSNETWORK'), 'list');
  expect(after.length === before + 1, 'one network created');
  await page.getByRole('link', { name: /^NW/ }).first().click();
  await page.getByTestId('gantt').waitFor();
});

await step('import page: a hostile file with a DOCTYPE is refused with a message', async () => {
  await go('/ps/network-import');
  await page.getByLabel('Project', { exact: true }).fill(PRJ);
  await page.getByLabel('Schedule file content').fill('<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><Project xmlns="http://schemas.microsoft.com/project"><Name>&e;</Name></Project>');
  await page.getByRole('button', { name: 'Preview' }).click();
  await page.getByRole('alert').first().waitFor();
});

await step('resource loading: two networks overload the welding crew, levelling proposes and applies later starts', async () => {
  NW2 = must(await api('/api/ps/docs/PSNETWORK', 'POST', { header: { project: PRJ, name: 'Second network (e2e demo)', companyCode: '1000', startDate: '2026-11-30' }, lines: [{ id: 'B10', name: 'Weld frames', duration: 10, resource: 'WELDER', units: 2 }] }), 'network 2').number;
  await go('/ps/resources');
  const t1 = page.getByRole('table', { name: 'Resource loading' });
  await t1.waitFor();
  const row = await text(t1.getByRole('row').filter({ hasText: 'WELDER' }));
  expect(/WELDER 2 4 \d+/.test(row), 'peak 4 against capacity 2: ' + row);
  await page.getByRole('button', { name: 'Calculate levelling' }).click();
  await page.getByTestId('level-summary').waitFor();
  const s1 = await text(page.getByTestId('level-summary'));
  expect(/after 0/.test(s1) && !/before 0/.test(s1), 'levelling removes overload: ' + s1);
  expect(await page.getByRole('table', { name: 'Levelled activities' }).getByRole('row').count() >= 3, 'activities');
  const doc = must(await api(`/api/ps/docs/PSNETWORK/${NW2}`), 'nw2');
  expect(!(doc.data.lines ?? []).some((l) => l.levelledStart), 'preview changed nothing');
  await page.getByRole('button', { name: 'Level and apply' }).click();
  await page.getByText(/Applied to \d+ network/).waitFor();
  const lv = must(await api('/api/ps/resources/loading'), 'loading').resources.find((r) => r.resource === 'WELDER');
  expect(lv.overloadedDays === 0, 'overload gone after apply: ' + lv.overloadedDays);
  await page.getByRole('table', { name: 'Resource loading' }).waitFor();
  await page.screenshot({ path: `${SHOTS}/levelling.png`, fullPage: true });
});

await step('a user without network permissions sees neither the screens nor the data', async () => {
  await logout();
  await login('sales', DEMO_PW);
  const r = await api('/api/ps/resources/loading');
  await go('/ps/psnetwork'); expect(await page.getByRole('link', { name: 'Activity networks' }).count() === 0, 'nav hidden');
  expect(r.status === 403 || r.status === 401, 'blocked ' + r.status);
});

await step('no browser errors', async () => { expect(consoleErrors.length === 0, 'console errors: ' + consoleErrors.join(' | ').slice(0, 300)); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
