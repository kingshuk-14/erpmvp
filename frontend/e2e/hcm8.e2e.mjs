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
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 404|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = async (path) => { await page.goto(BASE + '/#/pp/overview'); await page.goto(BASE + '/#' + path); };   // bounce so the page remounts and re-reads data written through the API
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
// Wave 8 closure rows, HCM: Phase 3 label on global assignments (HCM-002), manual-demand scope note (HCM-027), manual job posting record (HCM-005, A-600),
// click-to-sign offer acceptance evidence (HCM-008, A-602), HR approval routing flag present and off by default (HCM-003).
//   BASE=http://127.0.0.1:18929 node hcm8.e2e.mjs
let REQ, OFFER, EMPNO;
const cfg = async (key, value) => { const d = must(await api('/api/config/drafts', 'POST', { key, value, comment: 'e2e' }), 'draft ' + key); must(await api('/api/config/activate', 'POST', { key, version: d.version }), 'activate ' + key); };
const hdr = { name: 'W8 e2e Boss (e2e demo)', companyCode: '1000', costCentre: 'CC1000', position: 'Lead', employmentType: 'PERMANENT', joiningDate: '2025-01-01' };
await step('sign in as admin', async () => { await login('admin', ADMIN_PW); });
await step('global assignments are labelled Phase 3 for amounts, tax equalisation and shadow payroll', async () => {
  await page.goto(BASE + '/#/hcm/globalassign');
  await page.getByRole('note', { name: 'Phase 3 scope' }).waitFor();
  expect(/Phase 3/.test(await text(page.getByRole('note', { name: 'Phase 3 scope' }))), 'label text');
});
await step('workforce planning states manual demand entries and no automatic order-book feed', async () => {
  await page.goto(BASE + '/#/hcm/planning');
  await page.getByRole('note', { name: 'Planning scope' }).waitFor();
});
await step('the HR approval routing flag exists and is off', async () => {
  const keys = must(await api('/api/config/keys'), 'config keys');
  const k = (Array.isArray(keys) ? keys : keys.keys ?? []).find((x) => x.key === 'hcm.approvals.use_chains');
  expect(k && k.defaultValue !== true, JSON.stringify(k));
});
await step('prepare employee, requisition and application as admin', async () => {
  EMPNO = must(await api('/api/hcm/docs/EMPLOYEE', 'POST', { header: hdr, lines: [] }), 'employee').number;
  const rq = must(await api('/api/hcm/docs/REQUISITION', 'POST', { header: { title: 'W8 Analyst', companyCode: '1000', costCentre: 'CC1000', openings: 1, hiringManager: EMPNO, employmentType: 'PERMANENT', publicDescription: 'Analyse things (public text).' }, lines: [] }), 'requisition');
  REQ = rq.number;
  must(await api(`/api/hcm/docs/REQUISITION/${REQ}/actions/submit`, 'POST', {}), 'submit');
});
await step('a second person approves and the job is posted; a manual posting is recorded with URL and cost', async () => {
  await logout(); await login('hr', DEMO_PW);
  must(await api(`/api/hcm/docs/REQUISITION/${REQ}/actions/approve`, 'POST', {}), 'approve');
  await logout(); await login('admin', ADMIN_PW);
  must(await api(`/api/hcm/docs/REQUISITION/${REQ}/actions/post`, 'POST', { params: { jobBoard: true } }), 'post');
  const bad1 = await api(`/api/hcm/docs/REQUISITION/${REQ}/actions/recordposting`, 'POST', { params: { board: 'NAUKRI', url: 'naukri.com/x' } });
  expect(bad1.status >= 400, 'a URL without a scheme is refused');
  const r = must(await api(`/api/hcm/docs/REQUISITION/${REQ}/actions/recordposting`, 'POST', { params: { board: 'NAUKRI', url: 'https://www.naukri.com/job/w8', cost: 150000 } }), 'record');
  expect(r.data.manualPostingCost === 150000 && r.status === 'OPEN', JSON.stringify(r.data).slice(0, 200));
});
await step('offer: click to sign needs a typed name and stores the digest evidence, shown on the offer page', async () => {
  await cfg('hcm.recruiting.min_scorecards', 0);
  const cand = must(await api('/api/hcm/docs/CANDIDATE', 'POST', { header: { name: 'W8 Candidate (e2e demo)', email: 'w8.candidate@example.test', source: 'OTHER' }, lines: [] }), 'candidate');
  const app = must(await api('/api/hcm/docs/APPLICATION', 'POST', { header: { candidate: cand.number, requisition: REQ, appliedOn: D(0) }, lines: [] }), 'application');
  for (const a of ['screen', 'interview']) must(await api(`/api/hcm/docs/APPLICATION/${app.number}/actions/${a}`, 'POST', {}), a);
  must(await api(`/api/hcm/docs/APPLICATION/${app.number}/actions/offerstage`, 'POST', {}), 'offerstage');
  const o = must(await api('/api/hcm/docs/OFFER', 'POST', { header: { application: app.number, jobTitle: 'W8 Analyst', annualBase: 45000000, currency: 'INR', startDate: '2027-02-15', employmentType: 'PERMANENT', expiryDate: '2027-12-31' }, lines: [] }), 'offer');
  OFFER = o.number;
  must(await api(`/api/hcm/docs/OFFER/${OFFER}/actions/submit`, 'POST', {}), 'submit offer');
  await logout(); await login('hr', DEMO_PW);
  must(await api(`/api/hcm/docs/OFFER/${OFFER}/actions/approve`, 'POST', {}), 'approve offer');
  await logout(); await login('admin', ADMIN_PW);
  must(await api(`/api/hcm/docs/OFFER/${OFFER}/actions/send`, 'POST', {}), 'send');
  const noName = await api(`/api/hcm/docs/OFFER/${OFFER}/actions/accept`, 'POST', { params: { acceptedOn: D(0) } });
  expect(noName.status >= 400, 'accept without a typed name is refused');
  const acc = must(await api(`/api/hcm/docs/OFFER/${OFFER}/actions/accept`, 'POST', { params: { acceptedOn: D(0), signedName: 'W8 Candidate' } }), 'accept');
  expect(acc.data.acceptance?.method === 'CLICK_TO_SIGN', JSON.stringify(acc.data.acceptance));
  const v = must(await api(`/api/hcm/offers/${OFFER}/acceptance`), 'verify');
  expect(v.digestMatches === true && /qualified/i.test(v.label), JSON.stringify(v));
  await page.goto(BASE + `/#/hcm/offer/${OFFER}`);
  await page.getByLabel('Acceptance evidence').waitFor();
  expect(/Not a qualified electronic signature|not a qualified/i.test(await text(page.getByLabel('Acceptance evidence'))), 'label shown');
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
