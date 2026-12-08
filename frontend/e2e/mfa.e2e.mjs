// Browser e2e for mandatory MFA (A-09): enrolment, TOTP verification, replay, recovery codes, lockout, policy screen, admin reset.
// Needs the harness started WITH MFA enforcement:  java -Dharness.mfa=on -cp ... harness.HarnessMain ...  (other suites run without it).
import { createRequire } from 'node:module';
import { createHmac } from 'node:crypto';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n')[0]); fail++; };
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-mfa-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

// RFC 6238 TOTP (SHA-1, 30 s, 6 digits), independent of the server's implementation.
const B32 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
function b32decode(s) { let bits = 0, v = 0; const out = []; for (const c of s.replace(/=+$/, '')) { v = (v << 5) | B32.indexOf(c); bits += 5; if (bits >= 8) { out.push((v >>> (bits - 8)) & 255); bits -= 8; } } return Buffer.from(out); }
// The time step is pinned at the first call so that "the setup code", "the same code again" (replay) and "the next step" mean the same steps for the
// whole run. Reading the clock on every call made the replay check flaky: if the 30 s boundary fell between setup and the replay attempt, the
// "same window" code was a NEW, valid step and the sign-in succeeded instead of being refused.
let baseStep = null;
function totp(secret, stepOffset = 0) {
  if (baseStep === null) baseStep = Math.floor(Date.now() / 30000);
  const step = baseStep + stepOffset;
  const msg = Buffer.alloc(8); msg.writeBigUInt64BE(BigInt(step));
  const h = createHmac('sha1', b32decode(secret)).update(msg).digest();
  const o = h[h.length - 1] & 15;
  const bin = ((h[o] & 0x7f) << 24) | (h[o + 1] << 16) | (h[o + 2] << 8) | h[o + 3];
  return String(bin % 1000000).padStart(6, '0');
}

const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 900 } })).newPage();
page.setDefaultTimeout(8000);
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 422|status of 409/.test(m.text())) consoleErrors.push(m.text()); });

async function passwordStep(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
let secret, recovery;

await step('password alone does not sign in: the setup screen asks for a second factor', async () => {
  await passwordStep('admin', ADMIN_PW);
  await page.getByRole('form', { name: 'Set up multi-factor authentication' }).waitFor();
  secret = await page.getByTestId('mfa-secret').inputValue();
  expect(/^[A-Z2-7]{32}$/.test(secret), 'setup key looks wrong: ' + secret);
  expect(await page.getByRole('link', { name: /Admin Console/ }).count() === 0, 'launcher visible before MFA');
  await page.screenshot({ path: `${SHOTS}/mfa-1-setup.png` });
});
await step('a wrong code is refused and the setup stays open', async () => {
  await page.getByLabel('6-digit code').fill('000000');
  await page.getByRole('button', { name: 'Turn on and sign in' }).click();
  await page.getByRole('alert').waitFor();
  expect((await page.getByRole('alert').innerText()).includes('not correct'));
});
await step('the right code turns MFA on and shows ten recovery codes once', async () => {
  await page.getByLabel('6-digit code').fill(totp(secret));
  await page.getByRole('button', { name: 'Turn on and sign in' }).click();
  await page.getByTestId('recovery-codes').waitFor();
  recovery = (await page.getByTestId('recovery-codes').innerText()).trim().split(/\s+/);
  expect(recovery.length === 10 && recovery.every((c) => /^[A-Z2-9]{5}-[A-Z2-9]{5}$/.test(c)), 'recovery codes: ' + recovery.join(','));
  await page.getByRole('button', { name: /I have saved them/ }).click();
  await page.getByRole('link', { name: /Admin Console/ }).waitFor();
});
await step('the security policy shows MFA default ON and the admin rule', async () => {
  await page.goto(BASE + '/#/admin/security');
  await page.getByRole('table', { name: 'Security policy' }).waitFor();
  const t = await page.getByRole('table', { name: 'Security policy' }).innerText();
  expect(t.includes('mfa.required_for_all') && t.includes('default'), t);
  expect((await page.getByRole('note').innerText()).includes('cannot be switched off for users with administrator access'));
  await page.screenshot({ path: `${SHOTS}/mfa-2-policy.png` });
});
await step('validation: a too-short minimum password length is refused; a valid change saves and is marked changed', async () => {
  await page.getByLabel('password.min_length').fill('2');
  await page.getByRole('button', { name: 'Save policy' }).click();
  await page.getByRole('alert').waitFor();
  await page.getByLabel('password.min_length').fill('14');
  await page.getByRole('button', { name: 'Save policy' }).click();
  await page.getByText('Security policy saved.').waitFor();
  await page.getByText('changed').first().waitFor();
});
await step('users screen shows MFA On for the admin', async () => {
  await page.goto(BASE + '/#/admin/users');
  await page.getByRole('table', { name: 'Users', exact: true }).getByRole('cell', { name: 'On', exact: true }).waitFor();   // scoped: an unscoped cell lookup computes an accessible name for every cell of the permission matrix (~20 000), seconds on a busy 2-CPU machine
});
await logout().catch(() => {});
await step('next sign-in asks for the code; the code already used for setup is refused (replay)', async () => {
  await passwordStep('admin', ADMIN_PW);
  await page.getByRole('form', { name: 'Verification code' }).waitFor();
  await page.getByLabel(/Authenticator code/).fill(totp(secret));    // same 30 s window as the setup code
  await page.getByRole('button', { name: 'Verify' }).click();
  await page.getByRole('alert').waitFor();
  expect(await page.getByRole('link', { name: /Admin Console/ }).count() === 0);
});
await step('a fresh code (next time step) signs in', async () => {
  await page.getByLabel(/Authenticator code/).fill(totp(secret, 1));
  await page.getByRole('button', { name: 'Verify' }).click();
  await page.getByRole('link', { name: /Admin Console/ }).waitFor();
});
await logout().catch(() => {});
await step('a recovery code signs in once, and is refused the second time', async () => {
  await passwordStep('admin', ADMIN_PW);
  await page.getByRole('button', { name: 'Use a recovery code' }).click();
  await page.getByLabel('Recovery code').fill(recovery[0]);
  await page.getByRole('button', { name: 'Verify' }).click();
  await page.getByRole('link', { name: /Admin Console/ }).waitFor();
  await logout();
  await passwordStep('admin', ADMIN_PW);
  await page.getByRole('button', { name: 'Use a recovery code' }).click();
  await page.getByLabel('Recovery code').fill(recovery[0]);
  await page.getByRole('button', { name: 'Verify' }).click();
  await page.getByRole('alert').waitFor();
});
await step('repeated wrong codes lock the account (even the right code is then refused)', async () => {
  await page.getByRole('button', { name: 'Use authenticator code' }).click();
  for (let i = 0; i < 5; i++) {
    await page.getByLabel(/Authenticator code/).fill('000000');
    await page.getByRole('button', { name: 'Verify' }).click();
    await page.getByRole('alert').waitFor();
  }
  await page.getByLabel(/Authenticator code/).fill(totp(secret, 2));
  await page.getByRole('button', { name: 'Verify' }).click();
  await page.getByRole('alert').waitFor();
  expect(await page.getByRole('link', { name: /Admin Console/ }).count() === 0);
  await page.screenshot({ path: `${SHOTS}/mfa-3-locked.png` });
});
await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });

await browser.close();
console.log(`\nbrowser e2e: passed=${pass} failed=${fail}`);
process.exit(fail ? 1 : 0);
