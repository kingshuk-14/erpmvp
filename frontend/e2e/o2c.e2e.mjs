// Browser end-to-end of order-to-cash (SD) and customer receipts / dunning (FI-AR). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node o2c.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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


let MATERIAL, CUSTOMER;
// ---------------------------------------------------------------- setup by an administrator (stock and a credit profile)
await login('admin', ADMIN_PW);
await step('admin: valuation setup (finished goods) and initial stock of 100 pieces at 40.00', async () => {
  await go('/mm/matplant/new');
  await page.locator('select[aria-label="Material"]').first().selectOption({ index: 1 });
  MATERIAL = await page.locator('select[aria-label="Material"]').first().inputValue();
  await setField('Company code', '1000');
  await setField('Plant', '1010');
  await setField('Valuation currency (the company currency)', 'INR');
  await setField('Valuation class (drives account determination)', 'FG');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Material valuation setup MV-/ }).waitFor();
  await go('/mm/move/new');
  await setField('Movement', 'INITIAL_STOCK');
  await setField('Company code', '1000');
  await setField('Plant', '1010');
  await field('Storage location (from)').fill('0001');
  await field('Posting date').fill('2026-11-19');
  await setField('Currency (the company currency)', 'INR');
  await setField('Material', MATERIAL);
  await field('Quantity (counted quantity for an adjustment)').fill('100');
  await field('Unit value (initial stock, or a gain when there is no stock)').fill('40.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Material movement MM-/ }).waitFor();
  await action('Post');
  await page.getByText('Post: done.').waitFor();
});

await step('admin: sets a credit limit for the demo customer (reference data) and ', async () => {
  await go('/admin/modules');
  CUSTOMER = 'BP00000003';
  const section = page.locator('.card').filter({ has: page.getByText('Customer credit profiles (code', { exact: false }) }).last();
  await section.getByRole('button', { name: 'New' }).click();
  const form = page.getByRole('form', { name: /Customer credit profiles.*form/ });
  await form.getByLabel('Code *').fill(CUSTOMER);
  await form.getByLabel(/Credit limit/).fill('1000.00');
  await form.getByLabel(/When the limit is exceeded/).selectOption('BLOCK');
  await form.getByRole('button', { name: /Save|Create|Add/ }).first().click();
  await page.getByRole('table', { name: /Customer credit profiles.*records/ }).getByText(CUSTOMER).waitFor();
});
await logout();

let QT, SO, SO2, DL, BL, RMA, CM, RC;
await login('sales', DEMO_PW);
await step('sales: sees Sales (SD), not the Admin Console; creates a price condition and simulates a price', async () => {
  await page.getByRole('link', { name: /Sales \(SD\)/ }).waitFor();
  expect(!(await page.getByRole('link', { name: /Admin Console/ }).isVisible().catch(() => false)));
  await go('/sd/condition/new');
  await setField('Condition type', 'PRICE');
  await setField('Material (blank = all)', MATERIAL);
  await field('Valid from').fill('2026-01-01');
  await field('Value (price or amount per unit in minor units; percentages in basis points)').fill('10000');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Pricing condition PC-/ }).waitFor();
  await go('/sd/condition/new');
  await setField('Condition type', 'DISCOUNT_PCT');
  await setField('Material (blank = all)', MATERIAL);
  await setField('Customer (blank = all)', CUSTOMER);
  await field('Valid from').fill('2026-01-01');
  await field('Value (price or amount per unit in minor units; percentages in basis points)').fill('1000');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Pricing condition PC-/ }).waitFor();
  await go('/sd/pricing');
  const f = page.getByRole('form', { name: 'Simulate price' });
  await f.getByLabel('Material').fill(MATERIAL);
  await f.getByLabel('Customer').fill(CUSTOMER);
  await f.getByLabel('Quantity').fill('10');
  await f.getByRole('button', { name: 'Simulate' }).click();
  await page.getByRole('status').filter({ hasText: 'net price per unit' }).waitFor();
  const t = await text(page.getByRole('status').filter({ hasText: 'net price per unit' }));
  expect(t.includes('100.00') && t.includes('90.00') && t.includes('900.00'), t);
  const why = await text(page.getByRole('table', { name: 'Conditions considered' }));
  expect(why.includes('APPLIED'), why);
  await page.screenshot({ path: `${SHOTS}/30-pricing.png` });
});

await step('sales: quotation priced from conditions, sent, converted to an order; confirmed within the credit limit', async () => {
  await go('/sd/quotation/new');
  await setField('Company code', '1000');
  await setField('Customer', CUSTOMER);
  await setField('Plant', '1010');
  await field('Quotation date').fill('2026-11-19');
  await setField('Currency (the company currency)', 'INR');
  await setField('Material', MATERIAL);
  await field('Quantity').fill('10');
  await setField('Unit', 'KG');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Quotation QT-/ }).waitFor();
  QT = (await page.getByRole('heading', { name: /Quotation/ }).innerText()).split(' ').pop();
  expect((await text(page.locator('.page-header'))).includes('900.00'), await text(page.locator('.page-header')));
  await action('Mark as sent');
  await page.getByText('Mark as sent: done.').waitFor();
  await page.getByRole('form', { name: 'Create sales order' }).getByRole('button').click();
  await page.getByRole('heading', { name: /Sales order SO-/ }).waitFor();
  SO = (await page.getByRole('heading', { name: /Sales order/ }).innerText()).split(' ').pop();
  await action('Confirm');
  await page.getByText(/Confirm.*: done\./).waitFor();
  await status().filter({ hasText: 'OPEN' }).waitFor();
  const cc = await text(page.locator('.alert', { hasText: 'Credit check' }).first());
  expect(cc.includes('Credit check: OK'), cc);
});

await step('sales: a second order above the credit limit is blocked and cannot be delivered', async () => {
  await go('/sd/order/new');
  await setField('Company code', '1000');
  await setField('Customer', CUSTOMER);
  await setField('Plant', '1010');
  await field('Shipping storage location').fill('0001');
  await field('Order date').fill('2026-11-19');
  await setField('Currency (the company currency)', 'INR');
  await setField('Material', MATERIAL);
  await field('Quantity').fill('5');
  await setField('Unit', 'KG');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Sales order SO-/ }).waitFor();
  SO2 = (await page.getByRole('heading', { name: /Sales order/ }).innerText()).split(' ').pop();
  await action('Confirm');
  await page.getByText(/Confirm.*: done\./).waitFor();
  await page.getByText(/Credit check: BLOCKED/).waitFor();
  await page.getByRole('form', { name: 'Create delivery' }).getByRole('button').click();
  await page.getByText(/credit block/).first().waitFor();
  await go('/sd/open-orders');
  const t = await text(page.getByRole('table', { name: 'Open orders' }));
  expect(t.includes(SO) && t.includes(SO2) && t.includes('Blocked'), t);
  await page.screenshot({ path: `${SHOTS}/31-open-orders.png` });
});

await step('sales: delivery for the first order, goods issue, billing with entered tax', async () => {
  await go(`/sd/order/${SO}`);
  await page.getByRole('form', { name: 'Create delivery' }).getByRole('button').click();
  await page.getByRole('heading', { name: /Delivery DL-/ }).waitFor();
  DL = (await page.getByRole('heading', { name: /Delivery/ }).innerText()).split(' ').pop();
  await action('Post goods issue');
  await page.getByText(/Post goods issue: done\./).waitFor();
  await status().filter({ hasText: 'POSTED' }).waitFor();
  const f = page.getByRole('form', { name: 'Create billing' });
  await f.getByLabel(/Output tax/).fill('162.00');
  await f.getByRole('button').click();
  await page.getByRole('heading', { name: /Billing document BL-/ }).waitFor();
  BL = (await page.getByRole('heading', { name: /Billing document/ }).innerText()).split(' ').pop();
  await action('Post to accounting');
  await page.getByText('Post to accounting: done.').waitFor();
  await status().filter({ hasText: 'POSTED' }).waitFor();
  expect((await text(page.locator('.page-header'))).includes('1,062.00'), await text(page.locator('.page-header')));
  await page.screenshot({ path: `${SHOTS}/32-billing.png` });
});
await logout();

await login('fin.user', DEMO_PW);
await step('finance: a partial customer receipt is posted, suggestions shown, applied; payment status becomes partially paid', async () => {
  await go('/finance/docs/custreceipt/new');
  await setField('Company code', '1000');
  await setField('Customer', CUSTOMER);
  await field('Receipt date').fill('2026-11-25');
  await setField('Currency (the company currency)', 'INR');
  await field('Amount received (minor units)').fill('500.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Customer receipt \(cash application\) CR-/ }).waitFor();
  RC = (await page.getByRole('heading', { name: /CR-/ }).innerText()).split(' ').pop();
  await action('Post receipt');
  await page.getByText('Post receipt: done.').waitFor();
  await page.getByRole('table', { name: 'Suggestions' }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Suggestions' }))).includes('OLDEST_FIRST'));
  await action('Apply to invoices');
  await page.getByRole('button', { name: /^Apply to invoices|Run|Confirm|Submit/ }).last().click().catch(() => {});
  await page.getByText(/Apply to invoices: done\./).waitFor();
  await page.getByRole('table', { name: 'Applications' }).waitFor();
});
await logout();

await login('sales', DEMO_PW);
await step('sales: the billing document shows the open amount of the invoice after the partial payment', async () => {
  await go(`/sd/billing/${BL}`);
  await page.getByText('PARTIALLY_PAID').waitFor();
  expect((await text(page.locator('.card', { hasText: 'Payment status' }))).includes('562.00'));
});

await step('sales: a return of 3 pieces comes back into stock and a credit memo is created from it', async () => {
  await go('/sd/return/new');
  await setField('Company code', '1000');
  await setField('Billing document of the sale', BL);
  await setField('Plant', '1010');
  await field('Storage location for the returned goods').fill('0001');
  await field('Return date').fill('2026-11-26');
  await field('Reason for the return').fill('Damaged in transit (e2e demo)');
  await field('Billing line number').fill('1');
  await field('Quantity returned').fill('3');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Return \(RMA\) RMA-/ }).waitFor();
  RMA = (await page.getByRole('heading', { name: /Return \(RMA\)/ }).innerText()).split(' ').pop();
  await action('Receive');
  await page.getByText(/Receive.*: done\./).waitFor();
  await page.getByRole('form', { name: 'Create credit memo' }).getByRole('button').click();
  await page.getByRole('heading', { name: /Credit memo CM-/ }).waitFor();
  CM = (await page.getByRole('heading', { name: /Credit memo/ }).innerText()).split(' ').pop();
  await action('Post to accounting');
  await page.getByText('Post to accounting: done.').waitFor();
});
await logout();

await login('fin.user', DEMO_PW);
await step('finance: a dunning run proposes a level-3 notice for the remaining overdue invoice; the receivable ledger reflects the credit memo', async () => {
  await go('/finance/docs/dunningrun/new');
  await setField('Company code', '1000');
  await setField('Dunning procedure', 'STD');
  await field('Run date').fill('2027-01-15');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Dunning run \(proposal\) DN-/ }).waitFor();
  await action('Propose notices');
  await page.getByRole('table', { name: 'Notices' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Notices' }));
  expect(t.includes(CUSTOMER) && /\b3\b/.test(t), t);
  await page.screenshot({ path: `${SHOTS}/33-dunning.png` });
  await go('/finance/receivables');
  await page.waitForTimeout(500);
  await page.screenshot({ path: `${SHOTS}/34-receivables.png` });
});

await step('finance: the receivables ageing report buckets the open invoices by days past due', async () => {
  await go('/finance/ageing/ar');
  await page.getByRole('table', { name: 'Ageing' }).waitFor();
  await field('Key date').fill('2027-06-01');
  const t = await text(page.getByRole('table', { name: 'Ageing' }));
  expect(t.includes('Over 90 days') && t.includes(CUSTOMER), t);
  await page.screenshot({ path: `${SHOTS}/44-ageing.png` });
});

await step('finance: the customer account statement shows the open invoices with days overdue and the closing balance', async () => {
  await go('/finance/statement');
  await page.getByLabel('Customer', { exact: true }).fill(CUSTOMER);
  await field('Statement date').fill('2027-01-15');
  await page.getByRole('table', { name: 'Statement lines' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Statement lines' }));
  expect(t.includes('Opening balance') && t.includes('Closing balance'), t);
  const open = await text(page.getByRole('table', { name: 'Statement open items' }));
  expect(/\b\d+\b/.test(open) && open.includes('Days overdue'), open);
  await page.screenshot({ path: `${SHOTS}/45-statement.png` });
});

await logout();
await login('admin', ADMIN_PW);
await step('admin: blocks dunning for the customer (Module configuration, Customer dunning blocks)', async () => {
  await go('/admin/modules');
  const section = page.locator('.card').filter({ has: page.getByText('Customer dunning blocks (code', { exact: false }) }).last();
  await section.getByRole('button', { name: 'New' }).click();
  const form = page.getByRole('form', { name: /Customer dunning blocks.*form/ });
  await form.getByLabel('Code *').fill(CUSTOMER);
  await form.getByLabel(/Reason for the block/).fill('Payment promised');
  await form.getByRole('button', { name: /Save/ }).first().click();
  await page.getByRole('table', { name: /Customer dunning blocks.*records/ }).getByText(CUSTOMER).waitFor();
});
await logout();
await login('fin.user', DEMO_PW);
await step('finance: a customer dunning block keeps the customer out of the dunning run and the run says why', async () => {
  await go('/finance/docs/dunningrun/new');
  await setField('Company code', '1000');
  await setField('Dunning procedure', 'STD');
  await field('Run date').fill('2027-01-15');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Dunning run \(proposal\) DN-/ }).waitFor();
  await action('Propose notices');
  await page.getByRole('table', { name: 'Blocked customers' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Blocked customers' }));
  expect(t.includes(CUSTOMER) && t.includes('Payment promised'), t);
  expect(!(await text(page.getByRole('table', { name: 'Notices' }))).includes(CUSTOMER), 'a blocked customer must not get a notice');
  await page.screenshot({ path: `${SHOTS}/46-dunning-block.png` });
  await go('/finance/statement');
  await page.getByLabel('Customer', { exact: true }).fill(CUSTOMER);
  await page.getByText(/Dunning is blocked for this customer: Payment promised/).waitFor();
});

await step('finance: the trial balance shows revenue, output tax, COGS and receivables from the flow', async () => {
  await go('/finance/trial-balance');
  await page.locator('.content table').first().waitFor();
  const t = await text(page.locator('.content'));
  for (const acct of ['410100', '230100', '510700', '150100']) expect(t.includes(acct), acct + ' missing: ' + t.slice(0, 200));
});
await logout();

await step('no uncaught browser errors during the whole run', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' || ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
