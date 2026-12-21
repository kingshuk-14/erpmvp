// Browser end-to-end check of the migration reconciliation page (WP-15): run it against the harness ledger with a legacy trial balance that matches (no differences), then with a changed
// amount and bad rows (differences + reject file with reasons), see that the person who ran it cannot sign it off, and that a second user holding only the sign-off permission can.
import { createRequire } from 'node:module';
import { mkdirSync, readFileSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n')[0]); fail++; };
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-recon-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1100 }, acceptDownloads: true })).newPage();
page.setDefaultTimeout(8000);
const DEMO_PW = 'Recon-Demo-Pw-1!';
async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
const money = (minor) => (minor / 100).toFixed(2);
const CUT = '2030-12-31';
let TB = '';

await login('admin', ADMIN_PW);
await step('setup: a controller who may read and sign off but not run, and the legacy trial balance taken from the ledger', async () => {
  must(await api('/api/iam/roles', 'POST', { code: 'RECON_SIGNER', name: 'Reconciliation sign-off (e2e demo)', description: 'e2e' }), 'role');
  must(await api('/api/iam/roles/RECON_SIGNER/permissions', 'PUT', { permissions: ['fi.migration_recon.read', 'fi.migration_recon.signoff', 'admin.console.access'] }), 'permissions');
  must(await api('/api/iam/users', 'POST', { username: 'signer1', displayName: 'Signer (e2e demo)', password: DEMO_PW, roles: ['RECON_SIGNER'], scopes: { COMPANY_CODE: ['1000'] } }), 'user');
  const tb = must(await api(`/api/finance/trial-balance?company=1000&asOf=${CUT}`), 'trial balance');
  expect(tb.rows.length > 0, 'the harness ledger has balances');
  TB = 'legacyAccount,account,name,debit,credit\n' + tb.rows.map((r, i) => `L${i + 1},${r.code},${r.name.replace(/,/g, ' ')},${r.debit ? money(r.debit) : ''},${r.credit ? money(r.credit) : ''}`).join('\n') + '\n';
});

await step('admin opens Migration reconciliation, downloads a template and runs the matching trial balance: no differences', async () => {
  await page.getByRole('link', { name: /Admin Console/ }).click();
  await page.getByRole('link', { name: 'Migration reconciliation' }).click();
  await page.getByRole('heading', { name: 'Migration reconciliation' }).waitFor();
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Template for asset-register' }).click()]);
  expect(readFileSync(await dl.path(), 'utf8').startsWith('assetNo,assetClass'), 'template header');
  await page.getByLabel('Company code').fill('1000');
  await page.getByLabel('Cut-over date').fill(CUT);
  await page.getByLabel('Legacy trial balance (required)', { exact: true }).fill(TB);
  await page.getByRole('button', { name: 'Run reconciliation' }).click();
  await page.getByText('Reconciliation recorded.').waitFor();
  const sum = await page.getByLabel('Run summary').innerText();
  expect(/Run by admin/.test(sum), sum);
  await page.screenshot({ path: `${SHOTS}/recon-1-run.png`, fullPage: true });
  expect(/No differences/.test(sum), 'expected the ledger to agree with its own trial balance: ' + sum);
});

await step('a changed amount, an unknown account and bad rows give differences and a reject file with reasons', async () => {
  const lines = TB.trim().split('\n');
  const first = lines[1].split(',');   // legacyAccount,account,name,debit,credit: make the debit one paisa larger (or give a credit line a debit of 0.01)
  if (first[3]) first[3] = (Number(first[3]) + 0.01).toFixed(2); else { first[3] = '0.01'; first[4] = (Number(first[4]) - 0.01).toFixed(2); }
  lines[1] = first.join(',');
  const bad1 = lines.join('\n') + '\nX1,999999,Not an account,10.00,\nX2,160200,Negative,-3.00,\nX3,160200,Both,1.00,1.00\n';
  await page.getByLabel('Legacy trial balance (required)', { exact: true }).fill(bad1);
  await page.getByRole('button', { name: 'Run reconciliation' }).click();
  await page.getByLabel('Run summary').getByText(/difference/).waitFor();
  const t = await page.getByRole('table', { name: 'Trial balance differences' }).innerText();
  expect(/DIFFERENCE/.test(t) && /UNKNOWN_ACCOUNT/.test(t), t);
  const rej = await page.getByRole('table', { name: 'Rejected rows' }).innerText();
  expect(/unsigned/.test(rej) && /not both/.test(rej), rej);
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Download reject file' }).click()]);
  const csv = readFileSync(await dl.path(), 'utf8');
  expect(csv.startsWith('section,row,reason') && /unsigned/.test(csv), csv);
  await page.screenshot({ path: `${SHOTS}/recon-2-differences.png`, fullPage: true });
});

await step('the person who ran the reconciliation cannot sign it off (four eyes)', async () => {
  const t = await page.getByText(/You ran this reconciliation; a different controller must sign it off\./).first().innerText();
  expect(t.length > 0, 'message shown');
  expect(await page.getByRole('button', { name: 'Sign off this report' }).count() === 0, 'no sign-off button for the runner');
});
await logout();

await step('another user with only the sign-off permission needs a written explanation, then signs; the record shows who and when', async () => {
  await login('signer1', DEMO_PW);
  await page.goto(BASE + '/#/admin/migration-recon');
  await page.getByRole('heading', { name: 'Migration reconciliation' }).waitFor();
  expect(await page.getByRole('button', { name: 'Run reconciliation' }).count() === 0, 'the signer cannot run');
  const runs = page.getByRole('table', { name: 'Runs' });
  await runs.getByRole('row').filter({ hasText: 'OPEN' }).filter({ hasText: /[1-9]\d*\s*admin/ }).first().getByRole('button', { name: 'Open' }).click();
  const btn = page.getByRole('button', { name: 'Sign off this report' });
  await btn.waitFor();
  expect(await btn.isDisabled(), 'a run with differences needs a note first');
  await page.getByLabel('Sign-off note').fill('Differences are the e2e test rows; no real data was changed.');
  await btn.click();
  await page.getByText('Signed off.').waitFor();
  const rec = await page.getByLabel('Sign-off record').innerText();
  expect(/signer1/.test(rec) && /e2e test rows/.test(rec), rec);
  await page.screenshot({ path: `${SHOTS}/recon-3-signed.png`, fullPage: true });
  const cur = must(await api('/api/fi/migration-recon/current?company=1000'), 'current');
  expect(cur.signedBy === 'signer1' && cur.status === 'SIGNED_OFF', JSON.stringify(cur).slice(0, 200));
});

console.log(`\nmigration reconciliation e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
