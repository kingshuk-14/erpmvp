// Browser end-to-end of bank statement import and reconciliation (FI-005). Restart the stand-in harness first:
//   BASE=http://127.0.0.1:18080 node bank.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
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
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const field = (label) => page.locator(`.content [aria-label="${label}"]`).first();
const action = async (name) => { await page.getByRole('button', { name: new RegExp('^' + name) }).first().click(); };
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
async function params(vals) {
  for (const [label, v] of Object.entries(vals)) await page.locator(`[aria-label="${label}"]`).last().fill(v);
}

let CR, BS;
await login('admin', process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1');
await step('admin: a customer exists for the receipt', async () => {
  await go('/finance/docs/custreceipt/new');
  await page.locator('select[aria-label="Customer"]').first().waitFor();
});
const customer = await page.locator('select[aria-label="Customer"]').first().locator('option').nth(1).getAttribute('value');
await page.getByRole('button', { name: 'Sign out' }).click();
await page.getByLabel('Username').waitFor();

await login('fin.user', DEMO_PW);
await step('finance: post a customer receipt of 750.00 with a bank reference', async () => {
  await go('/finance/docs/custreceipt/new');
  await setField('Company code', '1000');
  await setField('Customer', customer);
  await field('Receipt date').fill('2026-11-25');
  await setField('Currency (the company currency)', 'INR');
  await field('Amount received (minor units)').fill('750.00');
  await field('Bank reference / remittance text').fill('NEFT test remittance');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Customer receipt \(cash application\) CR-/ }).waitFor();
  CR = (await page.getByRole('heading', { name: /CR-/ }).innerText()).split(' ').pop();
  await action('Post receipt');
  await page.getByText('Post receipt: done.').waitFor();
});

await step('finance: a statement that does not add up is refused at import', async () => {
  await go('/finance/docs/bankstmt/new');
  await setField('Company code', '1000');
  await field('Bank account (G/L account of the bank)').fill('160200');
  await field('Statement date').fill('2026-11-26');
  await setField('Currency (the company currency)', 'INR');
  await field('Opening balance (minor units, signed)').fill('100000');
  await field('Closing balance (minor units, signed)').fill('999');
  await page.locator('.content textarea').first().fill('2026-11-25,NEFT-77,Remittance ' + CR + ',750.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Bank statement .* BS-/ }).waitFor();
  await action('Import lines');
  await page.getByText(/does not add up/).waitFor();
});

await step('finance: correct the closing balance, import, match automatically, park the bank charge, reconcile', async () => {
  await page.getByRole('link', { name: 'Edit', exact: true }).first().click();
  await field('Closing balance (minor units, signed)').fill('174500');
  await page.locator('.content textarea').first().fill('date,reference,description,amount\n2026-11-25,NEFT-77,Remittance ' + CR + ',750.00\n2026-11-26,CHG,Bank charge,-5.00');
  await page.getByRole('button', { name: 'Save' }).click();
  BS = (await page.getByRole('heading', { name: /BS-/ }).innerText()).split(' ').pop();
  await action('Import lines');
  await page.getByRole('table', { name: 'Statement lines' }).waitFor();
  await action('Match automatically');
  await page.getByText('Match automatically: done.').waitFor();
  await page.getByRole('table', { name: 'Statement lines' }).getByText('MATCHED').waitFor();
  const t = await text(page.getByRole('table', { name: 'Statement lines' }));
  expect(t.includes('MATCHED') && t.includes('CUSTRECEIPT:' + CR) && t.includes('REFERENCE'), t);
  expect(t.includes('OPEN'), t);
  await page.screenshot({ path: `${SHOTS}/40-bank-matched.png` });
});

await step('finance: reconcile is refused while a line is open; parking it allows reconcile', async () => {
  await action('Mark reconciled');
  await page.getByText(/neither matched nor parked/).waitFor();
  await action('Park a line with a reason');
  await params({ 'Statement line number': '2', 'Why there is no book document yet': 'Bank charge, accountant books it' });
  await page.getByRole('button', { name: /^(Park a line with a reason|Run|Confirm|Submit)/ }).last().click();
  await page.getByText('Park a line with a reason: done.').waitFor();
  await action('Mark reconciled');
  await page.getByText('Mark reconciled: done.').waitFor();
  await page.getByText('RECONCILED').first().waitFor();
});

await step('finance: importing the same lines again is refused', async () => {
  await go('/finance/docs/bankstmt/new');
  await setField('Company code', '1000');
  await field('Bank account (G/L account of the bank)').fill('160200');
  await field('Statement date').fill('2026-11-27');
  await setField('Currency (the company currency)', 'INR');
  await field('Opening balance (minor units, signed)').fill('174500');
  await field('Closing balance (minor units, signed)').fill('249500');
  await page.locator('.content textarea').first().fill('2026-11-25,NEFT-77,Remittance ' + CR + ',750.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /BS-/ }).waitFor();
  await action('Import lines');
  await page.getByText(/already on statement/).waitFor();
});

await step('no uncaught browser errors during the whole run', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' || ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
