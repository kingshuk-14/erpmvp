// Browser end-to-end check of the app shell and Admin Console. Run against any running backend that serves frontend/dist
// (the stand-in harness does: see backend/standin/README.txt). Usage: BASE=http://127.0.0.1:18080 node shell.e2e.mjs
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
import { mkdirSync } from 'node:fs';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n')[0]); fail++; };
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 900 } })).newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 422|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };

await step('unauthenticated visit is redirected to the login form', async () => {
  await page.goto(BASE + '/#/admin/users');
  await page.getByRole('form', { name: 'Sign in' }).waitFor();
});
await step('wrong password shows a generic error and stays signed out', async () => {
  await login('admin', 'not-the-password');
  await page.getByRole('alert').waitFor();
  expect((await page.getByRole('alert').innerText()).includes('Sign-in failed'));
  expect(await page.getByLabel('Username').isVisible());
});
await step('admin signs in and the launcher offers Finance and Admin Console', async () => {
  await login('admin', ADMIN_PW);
  await page.getByRole('link', { name: /Finance \(FI\)/ }).waitFor();
  await page.getByRole('link', { name: /Admin Console/ }).waitFor();
  await page.screenshot({ path: `${SHOTS}/01-launcher.png` });
});
await step('Finance module opens and shows the trial balance (token sent on every call)', async () => {
  await page.getByRole('link', { name: /Finance \(FI\)/ }).click();
  await page.getByRole('link', { name: 'Trial balance', exact: true }).click();
  await page.getByRole('heading', { name: /Trial balance/i }).waitFor();
  await page.screenshot({ path: `${SHOTS}/02-finance-tb.png` });
});
await step('AI panel answers a trial-balance question through the permission-scoped tool', async () => {
  await page.getByRole('button', { name: 'AI assistant' }).click();
  await page.getByLabel('Message').fill('show the trial balance');
  await page.getByRole('button', { name: 'Ask' }).click();
  await page.locator('.ai-msg.assistant').filter({ hasText: 'Trial balance (IND_AS)' }).waitFor();
  expect((await page.locator('.ai-steps').innerText()).includes('fi.get_trial_balance'), 'tool step not shown');
  await page.screenshot({ path: `${SHOTS}/03-ai-panel.png` });
});
await step('AI panel: business-partner tool finds a demo partner', async () => {
  await page.getByLabel('Message').fill('find customer "Acme"');
  await page.getByRole('button', { name: 'Ask' }).click();
  await page.locator('.ai-msg.assistant').filter({ hasText: /business partner/i }).waitFor();
});
await step('Admin Console: Organisation lists the demo company and adds a company code', async () => {
  await page.goto(BASE + '/#/admin/organisation');
  await page.getByText('Demo Company India Pvt Ltd (demo)').waitFor();
  const f = page.getByRole('form', { name: 'Add organisation unit' });
  await f.getByLabel('Code', { exact: true }).fill('2000'); await f.getByLabel('Name').fill('E2E Company Ltd');
  await f.getByLabel('Country (ISO-2)').fill('IN'); await f.getByLabel('Currency (ISO-4217)').fill('INR');
  await f.getByRole('button', { name: 'Add' }).click();
  await page.getByRole('cell', { name: 'E2E Company Ltd' }).waitFor();
});
await step('Organisation: server-side validation errors are shown (unknown currency)', async () => {
  const f = page.getByRole('form', { name: 'Add organisation unit' });
  await f.getByLabel('Code', { exact: true }).fill('3000'); await f.getByLabel('Name').fill('Bad Currency Co');
  await f.getByLabel('Country (ISO-2)').fill('IN'); await f.getByLabel('Currency (ISO-4217)').fill('QQQ');
  await f.getByRole('button', { name: 'Add' }).click();
  await page.getByRole('alert').waitFor();
  expect(!(await page.getByRole('cell', { name: 'Bad Currency Co' }).count()), 'invalid unit was listed');
});
await step('Organisation: a plant can be added under the new company code', async () => {
  await page.getByRole('tab', { name: 'Plants' }).click();
  const f = page.getByRole('form', { name: 'Add organisation unit' });
  await f.getByLabel('Code', { exact: true }).fill('2010'); await f.getByLabel('Name').fill('E2E Plant');
  await f.getByLabel('Company code').fill('2000'); await f.getByLabel('Country (ISO-2)').fill('IN');
  await f.getByRole('button', { name: 'Add' }).click();
  await page.getByRole('cell', { name: 'E2E Plant' }).waitFor();
  await page.screenshot({ path: `${SHOTS}/04-organisation.png` });
});
await step('Users & roles: create a role, grant a permission in the matrix, save', async () => {
  await page.goto(BASE + '/#/admin/users');
  await page.getByRole('table', { name: 'Permission matrix' }).waitFor();
  const nr = page.getByRole('form', { name: 'New role' });
  await nr.getByLabel('Code').fill('E2E_ROLE'); await nr.getByLabel('Name').fill('E2E role');
  await nr.getByRole('button', { name: 'Create role' }).click();
  await page.getByRole('columnheader', { name: /E2E_ROLE/ }).waitFor();
  const box = page.getByLabel('E2E_ROLE masterdata.business_partner.read');
  expect(!(await box.isChecked()));
  await box.check();
  await page.getByRole('columnheader', { name: /E2E_ROLE \*/ }).waitFor(); // unsaved marker
  await page.getByRole('button', { name: 'Save E2E_ROLE' }).click();
  await page.getByText('E2E_ROLE saved.').waitFor();
  await page.screenshot({ path: `${SHOTS}/05-matrix.png` });
});
await step('Users & roles: create a user with that role and a company-code scope', async () => {
  const f = page.getByRole('form', { name: 'New user' });
  await f.getByLabel('Username').fill('e2e.user'); await f.getByLabel('Display name').fill('E2E User');
  await f.getByLabel('Initial password').fill('e2e-Passw0rd-xyz!');
  await f.getByLabel('Company codes (* = all)').fill('1000');
  await f.getByLabel('E2E_ROLE').check();
  await f.getByRole('button', { name: 'Create user' }).click();
  // Scoped to the Users table: the page also holds the permission matrix (~20 000 checkbox cells) and Playwright's accessible-name
  // computation over all of them took 25-45 s (profiled: getTextAlternativeInternal), which used to time this step out.
  await page.getByRole('table', { name: 'Users', exact: true }).getByRole('cell', { name: 'e2e.user', exact: true }).waitFor({ timeout: 30000 });
});
await step('Number ranges: create a range and see the next-number example', async () => {
  await page.goto(BASE + '/#/admin/numbering');
  await page.getByText('BUSINESS_PARTNER').waitFor();
  const f = page.getByRole('form', { name: 'New number range' });
  await f.getByLabel('Object key').fill('E2E_DOC'); await f.getByLabel('Prefix').fill('E2E-'); await f.getByLabel('Digits').fill('5');
  await f.getByRole('button', { name: 'Create range' }).click();
  await page.getByRole('row', { name: /E2E_DOC/ }).getByText('E2E-00001').waitFor();
  await page.screenshot({ path: `${SHOTS}/06-numbering.png` });
});
let bpNumber;
await step('Master data: create a business partner; number comes from the number range', async () => {
  await page.goto(BASE + '/#/admin/masterdata');
  const f = page.getByRole('form', { name: 'New business partner' });
  await f.getByLabel('Name').fill('E2E Trading Co'); await f.getByLabel('VENDOR').check();
  await f.getByRole('button', { name: 'Create' }).click();
  const row = page.getByRole('row', { name: /E2E Trading Co/ });
  await row.waitFor();
  bpNumber = (await row.locator('td').first().innerText()).trim();
  expect(/^BP\d{8}$/.test(bpNumber), 'unexpected number ' + bpNumber);
  await page.screenshot({ path: `${SHOTS}/07-masterdata.png` });
});
await step('Master data: search filters the list', async () => {
  await page.getByLabel('Search partners').fill('E2E Trading');
  await page.getByRole('row', { name: /E2E Trading Co/ }).waitFor();
  await page.waitForFunction(() => document.querySelectorAll('.tbl tbody tr').length === 1);
});
await step('Master data: materials and reference tabs render', async () => {
  await page.getByRole('tab', { name: 'Materials' }).click();
  await page.getByRole('table').getByText(/MAT\d{8}/).first().waitFor();
  await page.getByRole('tab', { name: 'Currencies & units' }).click();
  await page.getByRole('cell', { name: 'INR' }).first().waitFor();
});
await logout().catch(() => {});
await step('limited user: launcher has no Admin Console, /admin is refused, Finance is absent without fi permission', async () => {
  await login('e2e.user', 'e2e-Passw0rd-xyz!');
  await page.getByText('Welcome, E2E User').waitFor();
  expect((await page.getByRole('link', { name: /Admin Console/ }).count()) === 0, 'Admin tile visible');
  expect((await page.getByRole('link', { name: /Finance \(FI\)/ }).count()) === 0, 'Finance tile visible');
  await page.goto(BASE + '/#/admin/users');
  await page.getByText('Not permitted').waitFor();
  await page.goto(BASE + '/#/finance');
  await page.getByText('Not permitted').waitFor();
  await page.screenshot({ path: `${SHOTS}/08-limited-user.png` });
});
await step('limited user: API refuses what the UI hides (403, not just a hidden link)', async () => {
  const token = await page.evaluate(() => JSON.parse(sessionStorage.getItem('alphavyne.session')).token);
  const get = (p) => fetch(BASE + p, { headers: { Authorization: 'Bearer ' + token } }).then((r) => r.status);
  expect((await get('/api/iam/users')) === 403, 'iam users not 403');
  expect((await get('/api/finance/accounts')) === 403, 'finance accounts not 403');
  expect((await get('/api/masterdata/business-partners')) === 200, 'permitted call failed');
  expect((await fetch(BASE + '/api/iam/users')).status === 401, 'anonymous not 401');
});
await logout().catch(() => {});
await step('admin audit trail recorded the AI calls and the admin changes', async () => {
  const r = await fetch(BASE + '/api/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: 'admin', password: ADMIN_PW }) });
  const t = (await r.json()).token;
  const ev = await (await fetch(BASE + '/api/audit/events?limit=500', { headers: { Authorization: 'Bearer ' + t } })).json();
  const actions = new Set(ev.map((e) => `${e.module}.${e.action}`));
  expect(ev.some((e) => e.module === 'ai'), 'no ai audit events: ' + [...actions].join(','));
  expect(ev.some((e) => e.module === 'iam'), 'no iam audit events');
  expect(ev.some((e) => e.module === 'masterdata'), 'no masterdata audit events');
});
await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });

await browser.close();
console.log(`\nbrowser e2e: passed=${pass} failed=${fail}`);
process.exit(fail ? 1 : 0);
