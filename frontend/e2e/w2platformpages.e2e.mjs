// Browser end-to-end of the wave-1 platform admin pages (log and errors, data protection, access tools). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node ops.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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


const must = (r, m) => { if (r.status >= 300) throw new Error(`${m}: ${r.status} ${JSON.stringify(r.body)}`); return r.body; };
const setting = async (key, value) => { const d = must(await api('/api/config/drafts', 'POST', { key, value, comment: 'e2e' }), 'draft ' + key); must(await api('/api/config/activate', 'POST', { key, version: d.version }), 'activate ' + key); };
const heading = (re) => page.getByRole('heading', { name: re }).first().waitFor();

await login('admin', ADMIN_PW);

await step('documents: off notice, then a folder, an upload, check-out and versions', async () => {
  await go('/admin/documents');
  await heading(/^Documents$/);
  await page.getByText(/document store is switched off/).waitFor();
  await setting('documents.dms.enabled', true);
  await setting('documents.upload.scan_required', false);
  await page.reload();
  await page.getByLabel('Folder name').fill('Contracts');
  await page.getByRole('button', { name: 'Create folder' }).click();
  await page.getByRole('status').filter({ hasText: 'Folder created' }).waitFor();
  await page.getByRole('button', { name: 'Folder Contracts' }).click();
  await page.getByLabel('Upload file').setInputFiles({ name: 'msa.txt', mimeType: 'text/plain', buffer: Buffer.from('version one') });
  await page.getByRole('status').filter({ hasText: 'msa.txt uploaded' }).waitFor();
  await page.getByRole('table', { name: 'Documents' }).getByText('msa.txt').first().waitFor();
  await page.getByRole('button', { name: 'Check out msa.txt' }).click();
  await page.getByRole('status').filter({ hasText: 'Checked out' }).waitFor();
  await page.getByLabel('Check in msa.txt').setInputFiles({ name: 'msa.txt', mimeType: 'text/plain', buffer: Buffer.from('version two') });
  await page.getByRole('status').filter({ hasText: 'New version saved' }).waitFor();
  await page.getByRole('button', { name: 'Show versions of msa.txt' }).click();
  const vt = page.getByRole('table', { name: 'Versions' });
  await vt.locator('tbody tr').nth(1).waitFor({ timeout: 5000 }).catch(() => {});   // the versions load after the click
  const rows = await vt.locator('tbody tr').count();
  expect(rows === 2, 'two versions, got ' + rows);
});

await step('service accounts: off notice, create shows the secret once', async () => {
  await go('/admin/service-accounts');
  await heading(/^Service accounts$/);
  await page.getByText(/Service accounts is switched off/).waitFor();
  await setting('iam.svcaccount.enabled', true);
  must(await api('/api/iam/roles', 'POST', { code: 'FEED_READER', name: 'Feed reader (e2e demo)', description: 'e2e' }), 'role');
  must(await api('/api/iam/roles/FEED_READER/permissions', 'PUT', { permissions: ['records.feed.read'] }), 'role permissions');
  await page.reload();
  await page.getByLabel('Account id').fill('erp-feed');
  await page.getByLabel('Account name').fill('ERP feed (e2e demo)');
  await page.getByLabel('Account roles').fill('FEED_READER');
  await page.getByRole('button', { name: 'Create account' }).click();
  await page.getByLabel('Client secret').waitFor();
  expect((await page.getByLabel('Client secret').innerText()).length > 20, 'a secret is shown');
  await page.getByRole('table', { name: 'Service accounts' }).getByText('erp-feed').first().waitFor();
});

await step('emergency access: off notice and the request form', async () => {
  await go('/admin/emergency-access');
  await heading(/^Emergency access$/);
  await page.getByText(/Emergency access is switched off/).waitFor();
  await page.getByLabel('Emergency reason').waitFor();
});

await step('webhooks: off notice, empty tables, the form', async () => {
  await go('/admin/webhooks');
  await heading(/^Webhooks$/);
  await page.getByText(/Webhooks is switched off/).waitFor();
  await page.getByRole('table', { name: 'Subscriptions' }).waitFor();
  await page.getByLabel('Hook address').waitFor();
});

await step('inbound: off notice and the list', async () => {
  await go('/admin/inbound');
  await heading(/^Inbound messages$/);
  await page.getByText(/Inbound integration is switched off/).waitFor();
  await page.getByRole('table', { name: 'Inbound messages' }).waitFor();
});

await step('legal holds: place a hold, it is listed, lifting by the same person is refused', async () => {
  await go('/admin/legal-holds');
  await heading(/^Legal holds$/);
  await page.getByLabel('Hold subject').fill('ann.demo');
  await page.getByLabel('Hold case').fill('CASE-E2E');
  await page.getByLabel('Hold reason').fill('Court order received (e2e demo)');
  await page.getByRole('button', { name: 'Place hold' }).click();
  await page.getByRole('status').filter({ hasText: 'Hold placed' }).waitFor();
  await page.getByRole('table', { name: 'Legal holds' }).getByText('CASE-E2E').first().waitFor();
  await page.getByRole('button', { name: 'Lift hold CASE-E2E' }).click();
  await page.locator('.alert, [role=alert]').filter({ hasText: /someone other/i }).first().waitFor();
});

await step('read log: off notice and the tables', async () => {
  await go('/admin/read-log');
  await heading(/^Read log$/);
  await page.getByText(/The read log is switched off/).waitFor();
  await page.getByRole('table', { name: 'Read log entries' }).waitFor();
});

await step('hcm compa-ratio: refused while off, then shows the grade table', async () => {
  await go('/hcm/comparatio');
  await heading(/^Compa-ratio$/);
  await page.getByText(/switched off/).waitFor();
  await setting('hcm.comparatio.enabled', true);
  await page.reload();
  await page.getByRole('table', { name: 'Compa-ratio by grade' }).waitFor();
});

await step('hcm rates: lookup with no rate entered says so', async () => {
  await setting('hcm.rates.enabled', true);
  await go('/hcm/rates');
  await heading(/^Rates: per diem and mileage$/);
  await page.getByLabel('Location class').fill('A');
  await page.getByRole('button', { name: 'Look up per diem' }).click();
  await page.locator('.alert, [role=alert]').filter({ hasText: /No per-diem rate/ }).first().waitFor();
});

await step('hcm duplicates, subject actions, access log and offer link pages open', async () => {
  await go('/hcm/candidateduplicates'); await heading(/Possible duplicate candidates/);
  await go('/hcm/subjectactions'); await heading(/Subject export and erasure/);
  await page.getByLabel('Employee number').first().fill('E-1');
  await page.getByRole('button', { name: 'Prepare export' }).click();
  await page.locator('.alert, [role=alert]').first().waitFor();
  await go('/hcm/accesslog'); await heading(/^Access log$/);
  await go('/hcm/offerlink'); await heading(/Offer acceptance link/);
});

await step('public offer page: an invalid link says so and shows no offer', async () => {
  await logout();
  await page.goto(BASE + '/#/offer/not-a-real-token-0123456789abcdef');
  await page.getByRole('alert').filter({ hasText: /not valid/ }).waitFor();
  expect((await page.getByRole('button', { name: 'Accept offer' }).count()) === 0, 'no accept button');
});

await browser.close();
const realErrors = consoleErrors.filter((e) => !/Failed to load resource/.test(e));
if (realErrors.length) { console.log('console errors:', realErrors.slice(0, 3)); fail++; }
console.log(`w2platformpages: ${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
