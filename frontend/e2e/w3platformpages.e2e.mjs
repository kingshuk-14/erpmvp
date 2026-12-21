// Browser end-to-end of the wave-3 platform and HCM pages. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node w3platformpages.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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

await step('audit log: filters, paging controls and CSV export', async () => {
  await go('/admin/audit');
  await heading(/^Audit log$/);
  await page.getByRole('table', { name: 'Audit events' }).waitFor();
  await field('Module').fill('iam');
  await field('Action starts with').fill('LOGIN');
  await page.getByRole('table', { name: 'Audit events' }).locator('tbody tr').first().waitFor();
  const rows = await page.getByRole('table', { name: 'Audit events' }).locator('tbody tr').count();
  expect(rows > 0, 'sign-in events listed');
  await field('From date').fill('2999-01-01');
  await page.getByText('No audit entries match.').waitFor();
  await field('From date').fill('');
  await page.getByRole('table', { name: 'Audit events' }).waitFor();
  await page.getByText(/Page 1 of/).waitFor();
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Export CSV' }).click()]);
  expect(dl.suggestedFilename() === 'audit-trail.csv', 'file name ' + dl.suggestedFilename());
  await page.getByRole('status').filter({ hasText: 'exported' }).waitFor();
});

await step('security events: summary tiles, per day table', async () => {
  await go('/admin/security-events');
  await heading(/^Security events$/);
  await page.getByRole('group', { name: 'Security summary' }).waitFor();
  await page.getByRole('table', { name: 'Security events per day' }).waitFor();
  await page.getByLabel('Days to show').selectOption('30');
  await page.getByRole('group', { name: 'Security summary' }).waitFor();
});

await step('consent, data subject requests, overdue list and drill log', async () => {
  await go('/admin/privacy/consent'); await heading(/Consent record/);
  await go('/admin/privacy/privacyreq'); await heading(/Data subject request/);
  await setting('privacy.requests.enabled', true);
  await setting('privacy.request.response_days', 5);
  const made = must(await api('/api/privacy/docs/PRIVACYREQ', 'POST', { header: { subject: 'someone@example.com', requestType: 'ACCESS', receivedOn: '2020-01-02', channel: 'EMAIL' }, lines: [] }), 'request');
  await go('/admin/requests-overdue'); await heading(/Overdue data subject requests/);
  await page.getByRole('table', { name: 'Overdue requests' }).getByText(made.number).waitFor();
  await go('/admin/ops-docs/drill'); await heading(/Restore or recovery drill/);
  await setting('ops.drill.enabled', true);
  const dr = must(await api('/api/privacy/docs/DRILL', 'POST', { header: { drillType: 'BACKUP_RESTORE', heldOn: '2026-12-01', result: 'PASSED', evidence: 'TICKET-1' }, lines: [] }), 'drill');
  await go('/admin/ops-docs/drill/' + dr.number);
  await page.getByText(dr.number).first().waitFor();
});

await step('dashboard layout: hide a tile, it stays hidden after reload, reset brings it back', async () => {
  await go('/dashboards/hr');
  await page.getByRole('button', { name: 'Arrange' }).click();
  const boxes = page.getByRole('list', { name: 'Dashboard tiles' }).getByRole('checkbox');
  await boxes.first().waitFor();
  const n = await boxes.count();
  expect(n > 1, 'tiles to arrange: ' + n);
  const first = await boxes.first().getAttribute('aria-label');
  await boxes.first().uncheck();
  await page.getByRole('button', { name: 'Save for me' }).click();
  await page.getByRole('status').filter({ hasText: 'Saved for you' }).waitFor();
  await page.reload();
  await page.getByRole('button', { name: 'Arrange' }).click();
  const again = page.getByRole('list', { name: 'Dashboard tiles' }).getByRole('checkbox');
  await again.first().waitFor();
  expect((await again.count()) === n, 'all tiles still listed');
  await page.waitForFunction(() => !document.querySelector('[aria-label="Dashboard tiles"] input[type=checkbox]')?.checked, null, { timeout: 6000 }).catch(() => {});
  expect(!(await again.first().isChecked()), 'the first tile stays hidden after reload');
  await page.getByRole('button', { name: 'Reset to standard' }).click();
  await page.getByRole('status').filter({ hasText: 'standard arrangement' }).waitFor();
  await page.reload();
  await page.getByRole('button', { name: 'Arrange' }).click();
  await page.getByRole('list', { name: 'Dashboard tiles' }).getByRole('checkbox').first().waitFor();
  expect(await page.getByRole('list', { name: 'Dashboard tiles' }).getByRole('checkbox').first().isChecked(), 'tile shown again: ' + first);
});

await step('saved table views: hide a column, save the view, reload, apply it', async () => {
  await go('/admin/requests-overdue'); await heading(/Overdue data subject requests/);
  const table = page.getByRole('table', { name: 'Overdue requests' });
  await table.waitFor();
  await page.getByRole('button', { name: 'Choose columns' }).first().click();
  await page.getByRole('checkbox', { name: 'Type' }).uncheck();
  await page.keyboard.press('Escape');
  expect((await table.getByRole('columnheader', { name: 'Type' }).count()) === 0, 'the Type column is hidden');
  await page.getByRole('button', { name: 'Saved table views' }).first().click();
  await page.getByLabel('View name').fill('Without type');
  await page.getByRole('button', { name: 'Save current view' }).click();
  await page.getByRole('status').filter({ hasText: 'View saved' }).waitFor();
  await page.reload();
  await table.waitFor();
  expect((await table.getByRole('columnheader', { name: 'Type' }).count()) === 1, 'the Type column is back after reload');
  await page.getByRole('button', { name: 'Saved table views' }).first().click();
  await page.getByRole('button', { name: 'Apply view Without type' }).click();
  expect((await table.getByRole('columnheader', { name: 'Type' }).count()) === 0, 'the saved view hides the column again');
});

await step('archive page: off notice, empty list', async () => {
  await go('/admin/archive'); await heading(/Archive of issued output/);
  await page.getByText(/archive is switched off/).waitFor();
  await page.getByRole('table', { name: 'Archived items' }).waitFor();
});

await step('hcm comp-off expiry: closed first, then preview', async () => {
  await go('/hcm/compoffexpiry'); await heading(/Comp-off expiry/);
  await page.getByRole('button', { name: 'Preview' }).click();
  await page.locator('.alert, [role=alert]').first().waitFor();
  await setting('hcm.compoff.enabled', true);
  await setting('hcm.compoff.expiry_enforce', true);
  await page.getByRole('button', { name: 'Preview' }).click();
  await page.getByRole('status').filter({ hasText: 'Preview ready' }).waitFor();
  await page.getByRole('group', { name: 'Expiry result' }).waitFor();
});

await step('hcm pre-boarding admin, campaigns, data quality, retention and letter pages open', async () => {
  await go('/hcm/preboardinglink'); await heading(/Pre-boarding link/);
  await page.getByLabel('Onboarding number').fill('ONB-NONE');
  await page.getByRole('button', { name: 'Create link' }).click();
  await page.locator('.alert, [role=alert]').first().waitFor();
  await go('/hcm/campaignreport'); await heading(/Nurturing campaigns/);
  await go('/hcm/dataquality'); await heading(/Employee data quality/);
  await go('/hcm/retentionreport'); await heading(/HR retention report/);
  await go('/hcm/calendarfiles'); await heading(/Calendar files/);
  await page.getByLabel('Session number').fill('CSN-NONE');
  await page.getByRole('button', { name: 'Download invitation' }).click();
  await page.locator('.alert, [role=alert]').first().waitFor();
  await go('/hcm/letterpdf'); await heading(/HR letter PDF/);
  await page.getByLabel('Letter number').fill('HL-NONE');
  await page.getByRole('button', { name: 'Download PDF' }).click();
  await page.locator('.alert, [role=alert]').first().waitFor();
  await go('/hcm/nurturecamp'); await heading(/nurturing campaign/i);
  await go('/hcm/hrletter'); await heading(/HR letter/);
});

await step('public pages: invalid pre-boarding and opt-out links say so', async () => {
  await logout();
  await page.goto(BASE + '/#/preboarding/not-a-real-token-0123456789abcdef');
  await page.getByRole('alert').filter({ hasText: /not valid/ }).waitFor();
  await page.goto(BASE + '/#/nurture/optout/not-a-real-token-0123456789abcdef');
  await page.getByRole('button', { name: 'Stop messages' }).click();
  await page.getByRole('alert').first().waitFor();
});

await browser.close();
const realErrors = consoleErrors.filter((e) => !/Failed to load resource/.test(e));
if (realErrors.length) { console.log('console errors:', realErrors.slice(0, 3)); fail++; }
console.log(`w3platformpages: ${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
