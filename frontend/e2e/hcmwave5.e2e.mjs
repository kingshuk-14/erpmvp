// Browser end-to-end of HCM wave 5: time-clock punches into a timesheet, labour hours, country data fields, payroll structure screen, outbound requests (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node hcmwave5.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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


const must = (r, what) => { expect(r.status >= 200 && r.status < 300, `${what}: HTTP ${r.status} ${JSON.stringify(r.body)?.slice(0, 200)}`); return r.body; };
// Monday of the previous week and the day after it, so every punch is in the past whatever day the test runs
const mon = new Date(); mon.setUTCDate(mon.getUTCDate() - ((mon.getUTCDay() + 6) % 7) - 7);
const iso = (d) => d.toISOString().slice(0, 10);
const tue = new Date(mon); tue.setUTCDate(tue.getUTCDate() + 1);
let EMP, SHEET;

await login('admin', ADMIN_PW);
await step('setup: an employee exists and a punch is clocked in and out', async () => {
  await go('/hcm/orgchart');
  EMP = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Pia Punch (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Analyst', grade: 'G2', employmentType: 'PERMANENT', joiningDate: '2025-03-01', userName: 'pia' }, lines: [] }), 'employee').number;
  const p = must(await api('/api/hcm/docs/PUNCH', 'POST', { header: { employee: EMP, clockIn: iso(tue) + 'T09:00', activity: 'PRJ-E2E' }, lines: [] }), 'punch').number;
  const out = must(await api(`/api/hcm/docs/PUNCH/${p}/actions/clockout`, 'POST', { params: { at: iso(tue) + 'T17:30' } }), 'clock out');
  expect(out.data.minutes === 510, 'minutes ' + out.data.minutes);
});
await step('the punch list shows the punch and its page offers to put punches into a timesheet', async () => {
  await go('/hcm/punch');
  await page.getByRole('link', { name: 'Time-clock punches' }).waitFor();
  const row = page.locator('.content table tbody tr').first();
  expect(/PRJ-E2E|PN/.test(await text(row)), await text(row));
  await row.getByRole('link').first().click();
  await page.getByRole('group', { name: 'Punches to timesheet' }).waitFor();
  await page.getByLabel('Week starting').fill(iso(mon));
  await page.getByRole('button', { name: 'Put punches into timesheet' }).click();
  await page.getByText('Timesheet updated.').waitFor();
});
await step('the draft timesheet holds 8.5 hours, and approved hours reach the labour API', async () => {
  const sheets = must(await api('/api/hcm/docs/TIMESHEET?q=' + EMP), 'timesheets');
  const t = sheets.find((x) => x.data.employee === EMP);
  expect(t && t.status === 'DRAFT' && t.data.totalHoursMilli === 8500, JSON.stringify(t?.data));
  SHEET = t.number;
  expect(must(await api('/api/hcm/labour-hours?activity=PRJ-E2E'), 'labour').length === 0, 'drafts are not labour');
  must(await api(`/api/hcm/docs/TIMESHEET/${SHEET}/actions/submit`, 'POST', { params: {} }), 'submit');
  must(await api(`/api/hcm/docs/TIMESHEET/${SHEET}/actions/approve`, 'POST', { params: {} }), 'approve');
  const hours = must(await api('/api/hcm/labour-hours?activity=PRJ-E2E'), 'labour');
  expect(hours.length === 1 && hours[0].hoursMilli === 8500 && hours[0].employee === EMP, JSON.stringify(hours));
});
await step('country data fields: a definition makes the employee form validate the format', async () => {
  must(await api('/api/config/reference/hcm/COUNTRY_FIELD', 'POST', { code: 'ZZ-REG', active: true, fields: { country: 'ZZ', key: 'REG_NO', label: 'Registration number (e2e demo)', required: true, pattern: '[A-Z]{3}[0-9]{4}' } }), 'definition');
  const bad = await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Zed (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Analyst', employmentType: 'PERMANENT', joiningDate: '2025-03-01', workCountry: 'ZZ', countryData: 'REG_NO=abc' }, lines: [] });
  expect(bad.status === 422 && /format/.test(JSON.stringify(bad.body)), JSON.stringify(bad));
  const good = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: { name: 'Zed (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Analyst', employmentType: 'PERMANENT', joiningDate: '2025-03-01', workCountry: 'ZZ', countryData: 'REG_NO=ABC1234' }, lines: [] }), 'good');
  expect(good.data.countryAttributes.REG_NO === 'ABC1234', JSON.stringify(good.data));
});
await step('payroll is structure only: the screen loads and a run for an unknown pay group is refused', async () => {
  await go('/hcm/payrun');
  await page.getByRole('heading', { name: /Payroll run/ }).first().waitFor();
  const r = await api('/api/hcm/docs/PAYRUN', 'POST', { header: { payGroup: 'NOPE', periodStart: '2026-11-01', periodEnd: '2026-11-30', runType: 'REGULAR' }, lines: [] });
  expect(r.status === 422, 'status ' + r.status);
});
await step('workforce demand and outbound requests screens load; outbound requests cannot be typed in by hand', async () => {
  await go('/hcm/demand'); await page.getByRole('heading', { name: /Workforce demand/ }).first().waitFor();
  await go('/hcm/outbound'); await page.getByRole('heading', { name: /Outbound request/ }).first().waitFor();
  const r = await api('/api/hcm/docs/OUTBOUND', 'POST', { header: { channel: 'EMAIL', subject: 'x' }, lines: [] });
  expect(r.status === 422, 'status ' + r.status);
});
await logout();
await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
