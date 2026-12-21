// Browser end-to-end of the wave 3 HCM-009 career-site builder: configurable public page, application form into the recruiting pipeline, validation, spam guard and rate limits and replenishment (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node careers.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const context = await browser.newContext({ viewport: { width: 1360, height: 1000 } });
const page = await context.newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('response', (r) => { if (r.status() === 404) console.log('      (404: ' + r.url() + ')'); });
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[01349]|status of 42[0-9]|status of 409|ERR_INTERNET_DISCONNECTED|status of 404/.test(m.text())) consoleErrors.push(m.text()); });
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



const pubApi = (path, method = 'GET', body, headers = {}) => page.evaluate(async ([p, m, b, h]) => {
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', ...h }, body: b ? JSON.stringify(b) : undefined, credentials: 'omit' });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body, headers]);
const hcm = (kind, header, lines = []) => api(`/api/hcm/docs/${kind}`, 'POST', { header, lines });
let REQ, SITE;
const SECTIONS = [{ type: 'HERO', title: 'Join us', body: 'We make pumps that last.' }, { type: 'JOBS', title: 'Open roles' }, { type: 'FAQ', title: 'Questions', body: 'How long does it take? | About two weeks.' }];

await step('HR creates a requisition; admin approves it and posts it to the career site; a career site is built and published', async () => {
  await login('hr', DEMO_PW);
  const boss = must(await hcm('EMPLOYEE', { name: 'Hiring manager (careers e2e)', companyCode: '1000', costCentre: 'CC1000', position: 'Lead', employmentType: 'PERMANENT', joiningDate: '2025-04-01' }), 'boss');
  REQ = must(await hcm('REQUISITION', { title: 'Pump engineer (careers e2e)', companyCode: '1000', costCentre: 'CC1000', openings: 1, hiringManager: boss.number, employmentType: 'PERMANENT', justification: 'secret internal reason' }), 'req').number;
  await act('REQUISITION', REQ, 'submit', {}, 'hcm');
  await logout(); await login('admin', ADMIN_PW);
  await act('REQUISITION', REQ, 'approve', {}, 'hcm');
  await act('REQUISITION', REQ, 'post', { careerSite: true }, 'hcm');
  const bad = await api('/api/hcm/docs/CAREERSITE', 'POST', { header: { name: 'X', companyCode: '1000', slug: 'bad slug', headline: 'H' }, lines: SECTIONS });
  expect(bad.status === 400 || bad.status === 422, 'bad slug refused: ' + bad.status);
  SITE = must(await hcm('CAREERSITE', { name: 'Acme Careers (demo)', companyCode: '1000', slug: 'acme-careers', headline: 'Build things that last', brandColor: '#1a4d7c', contactEmail: 'people@example.invalid', privacyNotice: 'Demo privacy notice: we keep your application only for this hiring process.', consentText: 'I agree that my data is processed for this application.' }, SECTIONS), 'site').number;
  await go('/hcm/careersite/' + SITE);
  await page.getByText('Not published.').waitFor();
  await page.getByRole('button', { name: 'Publish on the public page of this system' }).click();
  await page.getByRole('link', { name: 'Open the public career page' }).waitFor();
});

await step('an anonymous visitor sees the page, the open job and nothing internal', async () => {
  await logout();
  await go('/careers/acme-careers');
  await page.getByTestId('career-site').waitFor();
  const t = await text(page.getByTestId('career-site'));
  expect(t.includes('Build things that last') && t.includes('Pump engineer (careers e2e)') && t.includes('How long does it take?'), t.slice(0, 300));
  expect(!t.includes('secret internal reason') && !t.includes('CC1000'), 'no internal data on the public page');
  const unknown = await pubApi('/api/public/careers/nope-nope'); expect(unknown.status === 404, 'unknown site is 404: ' + unknown.status);
  const draftLeak = await pubApi('/api/hcm/docs/REQUISITION'); expect(draftLeak.status === 401 || draftLeak.status === 403, 'the normal API stays closed: ' + draftLeak.status);
});

await step('the form validates, requires consent, and a valid application reaches the recruiting pipeline', async () => {
  await page.getByRole('button', { name: 'Apply for Pump engineer (careers e2e)' }).click();
  const form = page.getByRole('form', { name: 'Application form' });
  await form.getByLabel('Your name *').fill('Asha Verma');
  await form.getByLabel('Email *').fill('not-an-email');
  await page.waitForTimeout(2600);
  await form.getByRole('button', { name: 'Send application' }).click();
  await page.getByRole('alert').filter({ hasText: 'valid email' }).waitFor();
  await page.getByRole('alert').filter({ hasText: 'consent' }).waitFor();
  await form.getByLabel('Email *').fill('asha.verma@example.invalid');
  await form.getByLabel('A few words about you').fill('I build pumps.');
  await form.getByRole('checkbox').check();
  await form.getByRole('button', { name: 'Send application' }).click();
  await page.getByRole('status').filter({ hasText: 'Thank you' }).waitFor();
  await login('admin', ADMIN_PW);
  const apps = must(await api('/api/hcm/docs/APPLICATION'), 'apps').filter((a) => a.data.requisition === REQ);
  expect(apps.length === 1 && apps[0].data.channel === 'CAREER_SITE' && apps[0].status === 'APPLIED', JSON.stringify(apps.map((a) => a.data)));
  const cands = must(await api('/api/hcm/docs/CANDIDATE'), 'cands').filter((c) => c.data.email === 'asha.verma@example.invalid');
  expect(cands.length === 1 && cands[0].data.source === 'CAREER_SITE', 'candidate created');
  await go('/hcm/application/' + apps[0].number);
  await page.getByText(apps[0].number).first().waitFor();
});

await step('robots get a normal answer and nothing is stored; unknown fields and markup are refused; a spoofed forwarded-for header changes nothing', async () => {
  await logout();
  await go('/careers/acme-careers');
  await page.getByTestId('career-site').waitFor();
  const base = { requisition: REQ, name: 'Bot Person', email: 'bot@example.invalid', consent: true, formAgeMs: 9000 };
  const trap = await pubApi('/api/public/careers/acme-careers/apply', 'POST', { ...base, website: 'http://spam.invalid' }); expect(trap.status === 200 && trap.body.received === true, 'honeypot: ' + trap.status);
  const fast = await pubApi('/api/public/careers/acme-careers/apply', 'POST', { ...base, email: 'fast@example.invalid', website: '', formAgeMs: 50 }); expect(fast.status === 200, 'too fast: ' + fast.status);
  const unk = await pubApi('/api/public/careers/acme-careers/apply', 'POST', { ...base, website: '', isAdmin: true }); expect(unk.status === 400 || unk.status === 422, 'unknown field: ' + unk.status);
  const xss = await pubApi('/api/public/careers/acme-careers/apply', 'POST', { ...base, website: '', name: '<img src=x onerror=alert(1)>' }); expect(xss.status === 400 || xss.status === 422, 'markup in name: ' + xss.status);
  let limited = 0;
  for (let i = 0; i < 8; i++) { const r = await pubApi('/api/public/careers/acme-careers/apply', 'POST', { ...base, website: '', email: 'flood' + i + '@example.invalid' }, { 'X-Forwarded-For': '203.0.113.9' }); if (r.status === 429) limited++; }
  await login('admin', ADMIN_PW);
  const cands = must(await api('/api/hcm/docs/CANDIDATE'), 'cands');
  expect(!cands.some((c) => ['bot@example.invalid', 'fast@example.invalid'].includes(c.data.email)), 'robot submissions stored nothing');
  expect(limited === 0, 'the spoofable forwarded-for header is ignored unless an operator trusts it, so no per-address 429 here (the per-address limit is proven in the unit test)');
});

await step('taking the site offline makes the page disappear; a user without HR access cannot manage sites', async () => {
  await act('CAREERSITE', SITE, 'unpublish', {}, 'hcm');
  await logout();
  const gone = await pubApi('/api/public/careers/acme-careers'); expect(gone.status === 404, 'offline: ' + gone.status);
  await go('/careers/acme-careers');
  await page.getByRole('heading', { name: 'This page is not available.' }).waitFor();
  await login('employee', DEMO_PW);
  const r = await api('/api/hcm/docs/CAREERSITE'); expect(r.status === 403, 'employee cannot list sites: ' + r.status);
  const w = await api('/api/hcm/docs/CAREERSITE', 'POST', { header: { name: 'X', companyCode: '1000', slug: 'xx-xx', headline: 'H' }, lines: [] }); expect(w.status === 403, 'employee cannot create sites: ' + w.status);
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\ncareers e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
