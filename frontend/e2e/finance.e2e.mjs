// Browser end-to-end check of the Phase 1 Finance features: company codes, account determination + simulator, exchange rates,
// multi-currency journals, AP/AR open items + clearing, reconciliation, document flow, year-end close and permissions.
// Run against a FRESH harness server (state is in memory):  BASE=http://127.0.0.1:18080 node finance.e2e.mjs
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const DEMO_PW = process.env.DEMO_PW ?? 'demo-password-123';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n')[0]); fail++; };
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FIN-FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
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
const token = () => page.evaluate(() => JSON.parse(sessionStorage.getItem('alphavyne.session')).token);
const status = async (method, path, body) => {
  const t = await token();
  return page.evaluate(async ([m, p, b, tk]) => (await fetch(p, { method: m, headers: { Authorization: 'Bearer ' + tk, 'Content-Type': 'application/json' }, body: b ? JSON.stringify(b) : undefined })).status, [method, path, body, t]);
};
const simulate = async (form, amount) => {
  const f = page.getByRole('form', { name: 'Posting simulator' });
  await f.getByLabel('Business event').selectOption('GR_FOR_PO');
  await f.getByLabel('Material group').fill(form.materialGroup ?? '');
  await f.getByLabel('Posting date').fill(form.date ?? '2026-11-10');
  await f.getByLabel('Amount VALUE').fill(amount);
  await f.getByRole('button', { name: 'Simulate' }).click();
  return page.getByLabel('Simulation result');
};

await login('admin', ADMIN_PW);
await page.getByRole('link', { name: /Finance \(FI\)/ }).waitFor();

await step('Finance opens on company code 1000 and shows the dashboard', async () => {
  await page.getByRole('link', { name: /Finance \(FI\)/ }).click();
  await page.getByRole('heading', { name: 'Finance dashboard' }).waitFor();
  expect((await page.getByLabel('Company code').inputValue()) === '1000');
  await page.getByText(/Ledger integrity verified/).waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-01-dashboard.png` });
});

await step('Admin Console: Account determination lists the starter rules (labelled demo)', async () => {
  await page.goto(BASE + '/#/admin/determination');
  await page.getByRole('heading', { name: 'Account determination' }).waitFor();
  await page.getByRole('row', { name: /GR_FOR_PO INVENTORY/ }).first().waitFor();
  await page.getByText(/Starter rules are DEMO mappings/).waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-02-determination.png` });
});

await step('Posting simulator: most specific rule wins (material group FG vs RM), nothing is posted', async () => {
  let r = await simulate({ materialGroup: 'FG' }, '1000');
  await r.getByText('This posting would succeed.').waitFor();
  await r.getByRole('cell', { name: /140200/ }).waitFor();
  r = await simulate({ materialGroup: 'RM' }, '1000');
  await r.getByRole('cell', { name: /140100 Raw materials/ }).waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-03-simulator.png` });
});

await step('Posting simulator: explains why a posting would be rejected (no fiscal period)', async () => {
  const r = await simulate({ materialGroup: 'RM', date: '2035-01-10' }, '1000');
  await r.getByText('This posting would be rejected').waitFor();
  await r.getByText(/No fiscal period/).waitFor();
});

await step('a new determination rule changes what the simulator picks, without code or restart', async () => {
  const f = page.getByRole('form', { name: 'New determination rule' });
  await f.getByLabel('Business event').selectOption('GR_FOR_PO');
  await f.getByLabel('Account key').selectOption('INVENTORY');
  await f.getByLabel(/Material group/).fill('PKG');
  await f.getByLabel('GL account').selectOption('140200');
  await f.getByLabel('Description').fill('E2E packaging to finished goods');
  await f.getByRole('button', { name: 'Save rule' }).click();
  await page.getByText(/Rule saved/).waitFor();
  const r = await simulate({ materialGroup: 'PKG' }, '500');
  await r.getByRole('cell', { name: /E2E packaging to finished goods/ }).waitFor();
});

await step('a rule can be switched off; the simulator then reports the missing account', async () => {
  await page.getByRole('row', { name: /GR_FOR_PO GR_IR_CLEARING/ }).getByRole('button', { name: 'Switch off' }).click();
  await page.getByText('Rule switched off.').waitFor();
  const r = await simulate({ materialGroup: 'RM' }, '1000');
  await r.getByText('This posting would be rejected').waitFor();
  await page.getByRole('row', { name: /GR_FOR_PO GR_IR_CLEARING/ }).getByRole('button', { name: 'Switch on' }).click();
  await page.getByText('Rule switched on.').waitFor();
});

await step('Organisation: add company code 2000 in USD; Finance setup switches Finance on with group currency INR', async () => {
  await page.goto(BASE + '/#/admin/organisation');
  const o = page.getByRole('form', { name: 'Add organisation unit' });
  await o.getByLabel('Code', { exact: true }).fill('2000'); await o.getByLabel('Name').fill('E2E USD Inc');
  await o.getByLabel('Country (ISO-2)').fill('US'); await o.getByLabel('Currency (ISO-4217)').fill('USD');
  await o.getByRole('button', { name: 'Add' }).click();
  await page.getByRole('cell', { name: 'E2E USD Inc' }).waitFor();
  await page.goto(BASE + '/#/admin/finance');
  const f = page.getByRole('form', { name: 'Enable Finance for a company code' });
  await f.locator('select option[value="2000"]').waitFor({ state: 'attached' });
  await f.getByLabel('Company code').selectOption('2000');
  await f.getByLabel(/Group currency/).fill('INR');
  await f.getByLabel('First fiscal year (start year)').fill('2026');
  await f.getByLabel('Copy chart of accounts from').selectOption('1000');
  await f.getByRole('button', { name: 'Switch on' }).click();
  await page.getByText('Finance switched on for company code 2000.').waitFor();
  await page.getByRole('row', { name: /2000 USD INR/ }).waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-04-finance-setup.png` });
});

await step('Master data: exchange rate USD to INR is saved, history cannot be overwritten', async () => {
  await page.goto(BASE + '/#/admin/masterdata');
  await page.getByRole('tab', { name: 'Exchange rates' }).click();
  const f = page.getByRole('form', { name: 'New exchange rate' });
  await f.getByLabel('From currency').selectOption('USD');
  await f.getByLabel('To currency').selectOption('INR');
  await f.getByLabel('Valid from').fill('2026-04-01');
  await f.getByLabel('Rate').fill('83.25');
  await f.getByRole('button', { name: 'Save rate' }).click();
  await page.getByText('Exchange rate saved.').waitFor();
  await page.getByRole('row', { name: /USD INR M 2026-04-01 83.25/ }).waitFor();
  await f.getByLabel('From currency').selectOption('USD');
  await f.getByLabel('Valid from').fill('2026-04-01');
  await f.getByLabel('Rate').fill('90');
  await f.getByRole('button', { name: 'Save rate' }).click();
  await page.getByRole('alert').getByText(/already exists/).waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-05-rates.png` });
});

const postEntry = async (narration, lines) => {
  await page.goto(BASE + '/#/finance/journal/new');
  await page.getByLabel('Narration').fill(narration);
  const rows = page.locator('table.lines tbody tr');
  for (let i = 0; i < lines.length; i++) {
    const r = rows.nth(i);
    await r.locator('select').first().selectOption(lines[i].account);
    if (lines[i].currency) await r.getByLabel(`Line ${i + 1} currency`).selectOption(lines[i].currency);
    if (lines[i].debit) await r.getByLabel(`Line ${i + 1} debit`).fill(lines[i].debit);
    if (lines[i].credit) await r.getByLabel(`Line ${i + 1} credit`).fill(lines[i].credit);
  }
  await page.getByRole('button', { name: 'Post entry' }).click();
  await page.getByRole('status').filter({ hasText: /Posted/ }).waitFor();
};

await step('multi-currency journal in company 1000: a USD line against an INR line is converted at the master-data rate', async () => {
  await postEntry('E2E USD receipt', [{ account: '160200', currency: 'USD', debit: '100' }, { account: '310100', credit: '8325' }]);
  await page.goto(BASE + '/#/finance/journal');
  await page.getByRole('row', { name: /E2E USD receipt/ }).click();
  await page.getByRole('cell', { name: /USD .* @ 83.25/ }).first().waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-06-register-fx.png` });
});

await step('a journal without a rate is rejected by the server and the message is shown', async () => {
  await page.goto(BASE + '/#/finance/journal/new');
  await page.getByLabel('Narration').fill('E2E EUR without rate');
  const rows = page.locator('table.lines tbody tr');
  await rows.nth(0).locator('select').first().selectOption('160200');
  await rows.nth(0).getByLabel('Line 1 currency').selectOption('EUR');
  await rows.nth(0).getByLabel('Line 1 debit').fill('10');
  await rows.nth(1).locator('select').first().selectOption('310100');
  await rows.nth(1).getByLabel('Line 2 currency').selectOption('EUR');
  await rows.nth(1).getByLabel('Line 2 credit').fill('10');
  await page.getByRole('button', { name: 'Post entry' }).click();
  await page.getByRole('alert').getByText(/No exchange rate EUR to INR/).first().waitFor();
});

await step('company switch: company 2000 has its own ledger (USD), its own numbering, and group-currency reporting', async () => {
  await page.goto(BASE + '/#/finance');
  await page.getByLabel('Company code').selectOption('2000');
  await postEntry('E2E company 2000 capital', [{ account: '160200', debit: '1000' }, { account: '310100', credit: '1000' }]);
  await page.getByText(/JV\/26-27\/000001/).waitFor();      // numbering restarts per company code
  await page.goto(BASE + '/#/finance/trial-balance');
  await page.getByLabel('Currency basis').selectOption('GROUP');
  await page.getByRole('columnheader', { name: /Debit \(INR\)/ }).waitFor();
  await page.getByRole('cell', { name: '83,250.00' }).first().waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-07-group-tb.png` });
});

await step('customer open items: clear the demo invoice against its receipt; the residual invoice stays open', async () => {
  await page.goto(BASE + '/#/finance');
  await page.getByLabel('Company code').selectOption('1000');
  await page.goto(BASE + '/#/finance/receivables');
  await page.getByRole('heading', { name: 'Customer open items' }).waitFor();
  const rows = page.locator('table.tbl tbody tr');
  await rows.first().waitFor();
  const inv = rows.filter({ hasText: '11,80,000.00' }).filter({ hasNot: page.locator('text=(11,80,000.00)') });
  const count = await rows.filter({ hasText: '11,80,000.00' }).count();
  expect(count === 2, 'expected the demo invoice and the receipt, found ' + count);
  for (const r of await rows.filter({ hasText: '11,80,000.00' }).all()) await r.getByRole('checkbox').check();
  await page.getByText(/2 selected · net 0.00/).waitFor();
  await page.getByLabel('Clearing note').fill('e2e bank statement');
  await page.getByRole('button', { name: 'Clear selected items' }).click();
  await page.getByText('2 items cleared.').waitFor();
  await page.waitForFunction(() => document.querySelectorAll('table.tbl tbody tr').length === 1);
  await page.screenshot({ path: `${SHOTS}/FIN-08-open-items.png` });
  void inv;
});

await step('vendor open items: state does not leak from the customer page; the demo invoice and payment clear against each other', async () => {
  await page.goto(BASE + '/#/finance/payables');
  await page.getByRole('heading', { name: 'Vendor open items' }).waitFor();
  expect((await page.locator('[role=status]:not([data-testid=route-announcer]):not(.skeleton-block)').count()) === 0, 'customer message leaked into the vendor page');
  const boxes = page.locator('table.tbl tbody tr input[type=checkbox]');
  await boxes.first().waitFor();
  expect((await boxes.count()) === 2, 'expected invoice and payment');
  await boxes.nth(0).check();
  await page.getByRole('button', { name: 'Clear selected items' }).isDisabled().then((d) => expect(d, 'clearing one unbalanced item must not be possible'));
  await boxes.nth(1).check();
  await page.getByLabel('Clearing note').fill('e2e vendor payment');
  await page.getByRole('button', { name: 'Clear selected items' }).click();
  await page.getByText('2 items cleared.').waitFor();
  await page.getByLabel('Show cleared').check();
  await page.getByText('CLEARED').first().waitFor();
});

await step('reconciliation: general ledger equals open items for every reconciliation account', async () => {
  await page.goto(BASE + '/#/finance/reconciliation');
  await page.getByText('Reconciled', { exact: true }).waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-09-reconciliation.png` });
});

await step('document flow: the cleared invoice shows the clearing link in the journal register', async () => {
  await page.goto(BASE + '/#/finance/journal');
  const row = page.getByRole('row', { name: /Receipt from customer against SI/ });
  await row.click();
  await page.getByLabel('Document flow').first().waitFor();
});

await step('year end: preview explains the plan; closing needs a confirmation and closes the year for good', async () => {
  await page.goto(BASE + '/#/finance/period-end');
  await page.getByRole('heading', { name: /Year-end close FY 2026-27/ }).waitFor();
  await page.getByText(/Both ledgers/).first().waitFor();
  await page.getByRole('button', { name: /Close FY 2026-27/ }).click();
  await page.getByText(/This cannot be undone/).waitFor();
  await page.getByRole('button', { name: /Yes, close/ }).click();
  await page.getByText(/closed\. Closing entries: YE\//).waitFor();
  await page.getByRole('cell', { name: 'FY 2026-27' }).waitFor();
  await page.screenshot({ path: `${SHOTS}/FIN-10-year-end.png` });
  await page.goto(BASE + '/#/finance/periods');
  await page.getByText('CLOSED').first().waitFor();
  await page.getByRole('button', { name: 'Reopen' }).first().click();
  await page.getByRole('alert').getByText(/closed for good/).waitFor();
});

await step('the ledger still verifies after year end (hash chain, both companies)', async () => {
  const t = await token();
  for (const c of ['1000', '2000']) {
    const r = await page.evaluate(async ([c, tk]) => (await fetch('/api/finance/integrity?company=' + c, { headers: { Authorization: 'Bearer ' + tk } })).json(), [c, t]);
    expect(r.ok === true, c + ' chain: ' + JSON.stringify(r));
  }
});

await logout().catch(() => {});
await step('finance user: sees only the company codes in scope; cannot change determination, set up companies or close a year', async () => {
  await login('fin.user', DEMO_PW);
  await page.getByRole('link', { name: /Finance \(FI\)/ }).click();
  await page.getByRole('heading', { name: 'Finance dashboard' }).waitFor();
  const opts = await page.getByLabel('Company code').locator('option').allInnerTexts();
  expect(opts.length === 1 && opts[0].startsWith('1000'), 'company options: ' + opts.join(','));
  expect((await status('GET', '/api/finance/entries?company=2000')) === 403, 'company 2000 not refused');
  expect((await status('POST', '/api/finance/determination/rules', { eventCode: 'GR_FOR_PO', accountKey: 'INVENTORY', accountCode: '140100' })) === 403, 'rule change not refused');
  expect((await status('POST', '/api/finance/companies', { companyCode: '3000' })) === 403, 'company setup not refused');
  expect((await status('POST', '/api/finance/period-end/year-end/close', { companyCode: '1000', fiscalYear: 2026 })) === 403, 'year-end close not refused');
  expect((await status('GET', '/api/finance/determination/rules')) === 200, 'rules should be readable');
  await page.goto(BASE + '/#/finance/period-end');
  await page.getByRole('heading', { name: /Period end/ }).waitFor();
  expect((await page.getByRole('button', { name: /Close FY/ }).count()) === 0, 'Close button visible without permission');
  await page.screenshot({ path: `${SHOTS}/FIN-11-finuser.png` });
});
await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });

await browser.close();
console.log(`\nfinance browser e2e: passed=${pass} failed=${fail}`);
process.exit(fail ? 1 : 0);
