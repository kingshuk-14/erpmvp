// Browser end-to-end of the wave 2 sales and finance extensions: framework contracts with call-offs, customer portal, quote costing, export compliance, intercompany, treasury. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node o2c.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const SHOTS = process.env.SHOTS ?? '/tmp/avb_w8/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('response', (r) => { if (r.status() === 404) console.log('      (404: ' + r.url() + ')'); });
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[01349]|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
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



let MATERIAL, CUSTOMER = 'BP00000003', CONTRACT, ORDER, TICKET;
await login('admin', ADMIN_PW);

await step('contract: a quantity contract is created at an agreed price and activated', async () => {
  await go('/sd/contract/new');
  await setField('Company code', '1000');
  await setField('Customer', CUSTOMER);
  await setField('Kind: QUANTITY = target quantity per material, VALUE = one target value for the whole agreement', 'QUANTITY');
  await field('Valid from').fill('2026-11-01');
  await field('Valid to').fill(D(90));
  await setField('Currency (the company currency)', 'INR');
  await page.locator('.content select[aria-label="Material"]').first().selectOption({ index: 1 });
  MATERIAL = await page.locator('.content select[aria-label="Material"]').first().inputValue();
  await setField('Unit', 'KG');
  await field('Target quantity (QUANTITY contracts)').fill('50');
  await field('Agreed unit price (blank = priced from the pricing conditions at call-off)').fill('80.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Sales contract \/ framework agreement SC-/ }).waitFor();
  CONTRACT = (await page.getByRole('heading', { name: /framework agreement/ }).innerText()).split(' ').pop();
  await action('Activate');
  await page.getByText('Activate: done.').waitFor();
  const t = await text(page.getByRole('status', { name: 'Contract summary' }));
  expect(t.includes('4,000.00') || t.includes('4000.00'), t);
  await page.screenshot({ path: `${SHOTS}/40-contract.png` });
});

await step('contract: a call-off order is priced at the agreed price and consumes the target; an overrun is refused', async () => {
  const mk = async (q) => {
    await go('/sd/order/new');
    await setField('Company code', '1000');
    await setField('Customer', CUSTOMER);
    await setField('Plant', '1010');
    await field('Shipping storage location').fill('0001');
    await field('Order date').fill('2026-11-19');
    await setField('Currency (the company currency)', 'INR');
    await setField('Framework contract this order calls off (SD-003)', CONTRACT);
    await setField('Material', MATERIAL);
    await setField('Unit', 'KG');
    await field('Quantity').fill(q);
    await page.getByRole('button', { name: 'Save' }).click();
  };
  await mk('20');
  await page.getByRole('heading', { name: /Sales order SO-/ }).waitFor();
  expect((await text(page.locator('.page-header'))).includes('1,600.00'), await text(page.locator('.page-header')));
  ORDER = (await page.getByRole('heading', { name: /Sales order/ }).innerText()).split(' ').pop();
  await action('Confirm');
  await page.getByText(/Confirm.*done/).waitFor();
  await go('/sd/contract/' + CONTRACT);
  const t = await text(page.getByRole('status', { name: 'Contract summary' }));
  expect(t.includes('1,600.00') && t.includes('2,400.00'), t);
  expect((await text(page.getByRole('table', { name: 'Contract lines' }))).includes('30'), 'remaining 30');
  expect((await text(page.getByRole('table', { name: 'Call-off orders' }))).includes('OPEN'), 'call-off listed');
  await mk('40');
  await page.locator('.alert.error, [role="alert"]').filter({ hasText: /left on contract|only 30/ }).first().waitFor();
  await page.screenshot({ path: `${SHOTS}/41-contract-overrun.png` });
});

await step('contract: a contract with call-offs cannot be cancelled, only closed', async () => {
  await go('/sd/contract/' + CONTRACT);
  await action('Cancel');
  const f = page.getByRole('form', { name: 'Cancel parameters' });
  await f.getByLabel(/Reason/).fill('test');
  await f.getByRole('button', { name: 'Cancel' }).click();
  await page.locator('.alert.error, [role="alert"]').filter({ hasText: /call-off/ }).first().waitFor();
});


const PW = 'Cust-Portal-Pw-12345', OWN_PW = 'Customer-Own-Pw-6789';
// WP-13: the portal is off and its allow-list empty by default; enable it for the demo customer through the configuration API (as an administrator would in the Admin Console).
const setting = async (key, value) => {
  const call = (path, body) => page.evaluate(async ([p, b]) => { const lr = await fetch('/api/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: 'admin', password: b.pw }) }); const t = (await lr.json()).token; delete b.pw; const r = await fetch(p, { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: JSON.stringify(b) }); return { status: r.status, body: await r.json().catch(() => null) }; }, [path, body]);
  const d = await call('/api/config/drafts', { key, value, comment: 'e2e', pw: ADMIN_PW }); expect(d.status < 300, 'draft ' + key + ' ' + d.status);
  const a = await call('/api/config/activate', { key, version: d.body.version, pw: ADMIN_PW }); expect(a.status < 300, 'activate ' + key + ' ' + a.status);
};
await step('portal: stock is booked, the order is delivered with carrier and tracking and invoiced; a customer login is created', async () => {
  await go('/mm/matplant/new');
  await setField('Material', MATERIAL);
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
  await go('/sd/order/' + ORDER);
  await page.getByRole('form', { name: 'Create delivery' }).getByRole('button').click();
  await page.getByRole('heading', { name: /Delivery DL-/ }).waitFor();
  await action('Post goods issue');
  await page.getByText('Post goods issue: done.').waitFor();
  await action('Record carrier');
  const f = page.getByRole('form', { name: /Record carrier and tracking.*parameters/ });
  await f.getByLabel('Carrier').fill('Demo Freight');
  await f.getByLabel('Tracking reference').fill('TRK-777');
  await f.getByRole('button', { name: /Record carrier/ }).click();
  await page.getByText(/Record carrier and tracking.*done/).waitFor();
  await page.getByRole('form', { name: 'Create billing' }).getByRole('button').click();
  await page.getByRole('heading', { name: /Billing document BL-/ }).waitFor();
  await action('Post to accounting');
  await page.getByText('Post to accounting: done.').waitFor();
  await setting('sd.portal.allowed_customers', [CUSTOMER]);
  await setting('sd.portal.enabled', true);
  await go('/sd/custacct/new');
  await setField('Customer (the only customer this login can see)', CUSTOMER);
  await field('Login name (lower-case letters, digits, . _ @ -)').fill('cust.demo');
  await field('Name of the person').fill('Demo Customer Contact');
  await field('E-mail').fill('cust.demo@example.test');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Customer portal account CA-/ }).waitFor();
  await action('Create the login');
  const g = page.getByRole('form', { name: /Create the login.*parameters/ });
  await g.getByLabel(/Initial password/).fill(PW);
  await g.getByRole('button', { name: 'Create the login' }).click();
  await page.getByText(/Create the login.*done/).waitFor();
});
await logout();

await step('portal: the customer sees the portal tile, own order with shipped delivery, tracking and open invoice', async () => {
  // A-820: the handed-over password must be replaced before anything else is reachable (interstitial instead of the app)
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill('cust.demo');
  await page.getByLabel('Password').fill(PW);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('must-change').waitFor();
  expect(!(await page.getByRole('link', { name: /Customer portal|Admin Console|Sales \(SD\)/ }).isVisible().catch(() => false)), 'nothing else is reachable before the change');
  await page.getByLabel('Current password').fill(PW);
  await page.getByLabel('New password').fill(OWN_PW);
  await page.getByRole('button', { name: 'Change password' }).click();
  await page.getByLabel('Username').waitFor();
  await login('cust.demo', OWN_PW);
  await page.getByRole('link', { name: /Customer portal/ }).waitFor();
  await go('/customer-portal');
  expect(!(await page.getByRole('link', { name: /Admin Console|Sales \(SD\)/ }).isVisible().catch(() => false)), 'no internal tiles');
  await go('/customer-portal/orders');
  await page.getByRole('table', { name: 'My orders' }).getByText(ORDER).waitFor();
  await go('/customer-portal/orders/' + ORDER);
  const d = await text(page.getByRole('table', { name: 'Deliveries' }));
  expect(d.includes('SHIPPED') && d.includes('Demo Freight') && d.includes('TRK-777'), d);
  const i = await text(page.getByRole('table', { name: 'Order invoices' }));
  expect(i.includes('OPEN') && i.includes('1,600.00'), i);
  await page.screenshot({ path: `${SHOTS}/50-portal-order.png` });
  await go('/customer-portal/account');
  const b = await text(page.getByRole('table', { name: 'Open balance' }));
  expect(b.includes('1,600.00'), b);
});

await step('portal: another customer\'s order is not found and an internal screen is closed to the customer', async () => {
  await go('/customer-portal/orders/SO-9999999');
  await page.locator('.alert.error, [role="alert"]').first().waitFor();
  await go('/sd/order');
  await page.waitForTimeout(800);
  expect(!(await page.getByRole('table').first().isVisible().catch(() => false)) || (await text(page.locator('.content'))).toLowerCase().includes('not'), 'internal list not shown');
});

await step('portal: the customer raises a ticket and writes a message', async () => {
  await go('/customer-portal/tickets');
  const f = page.getByRole('form', { name: 'New ticket' });
  await f.getByLabel('Subject').fill('Packaging damaged');
  await f.getByLabel('Description').fill('The outer box was crushed.');
  await f.getByRole('button', { name: 'Raise ticket' }).click();
  await page.getByRole('heading', { name: /Ticket TK-/ }).waitFor();
  TICKET = (await page.getByRole('heading', { name: /Ticket TK-/ }).innerText()).split(':')[0].split(' ').pop();
  await page.getByLabel('Your message').fill('Photos available on request.');
  await page.getByRole('button', { name: 'Send' }).click();
  await page.getByText('Photos available on request.').waitFor();
});
await logout();

await login('admin', ADMIN_PW);
await step('portal: support replies from CRM and the customer sees it in the portal', async () => {
  await go('/crm/ticketmsg/new');
  await setField('Service ticket', TICKET);
  await field('Message to the customer (the customer sees it in the portal)').fill('Please send the photos; a replacement is on the way.');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Ticket message/ }).waitFor();
  await logout();
  await login('cust.demo', OWN_PW);
  await go('/customer-portal/tickets/' + TICKET);
  await page.getByText('a replacement is on the way').waitFor();
  expect((await text(page.getByRole('list', { name: 'Conversation' }))).includes('Support'), 'sender shown');
  await logout();
  await login('admin', ADMIN_PW);
});

await step('intercompany: the elimination run screen validates its companies (positive flow is unit-tested)', async () => {
  await go('/finance/docs/icelim');
  await page.getByRole('heading', { name: /Intercompany elimination/i }).first().waitFor();
  await go('/finance/docs/icelim/new');
  await field('Group companies, comma separated (like 1000,2000)').fill('1000,9999');
  await field('Eliminate open items up to (date)').fill('2026-11-30');
  await setField('Group currency of the consolidation', 'INR');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.locator('.alert.error, [role="alert"]').filter({ hasText: /9999 is not set up/ }).first().waitFor();
});

await step('treasury: the cash position page shows the position, the stubbed bank connection and an eight-week forecast', async () => {
  await go('/finance/treasury');
  await page.getByRole('status', { name: 'Cash position' }).waitFor();
  const t = await text(page.getByRole('status', { name: 'Cash position' }));
  expect(t.includes('STUB (not connected)'), t);
  expect((await page.getByRole('table', { name: 'Cash forecast' }).locator('tbody tr').count()) === 8, 'eight weeks');
});

await step('export: a loaded restriction refuses an order to a blocked country', async () => {
  await go('/admin/modules');
  const section = page.locator('.card').filter({ has: page.getByText('Export restrictions you maintain', { exact: false }) }).last();
  await section.getByRole('button', { name: 'New' }).click();
  const form = page.getByRole('form', { name: /Export restrictions.*form/ });
  await form.getByLabel('Code *').fill('DEMO-ZZ');
  await form.getByLabel(/What is screened/).selectOption('COUNTRY');
  await form.getByLabel(/Country code, partner number or material number/).fill('ZZ');
  await form.getByLabel(/BLOCK refuses/).selectOption('BLOCK');
  await form.getByLabel(/Reason or list reference/).fill('Demo restriction list entry');
  await form.getByRole('button', { name: /Save|Create|Add/ }).first().click();
  await page.getByRole('table', { name: /Export restrictions.*records/ }).getByText('DEMO-ZZ').waitFor();
  await go('/sd/order/new');
  await setField('Company code', '1000');
  await setField('Customer', CUSTOMER);
  await setField('Plant', '1010');
  await field('Shipping storage location').fill('0001');
  await field('Order date').fill('2026-11-19');
  await setField('Currency (the company currency)', 'INR');
  await field('Destination country code (screened against your export restrictions)').fill('ZZ');
  await setField('Material', MATERIAL);
  await setField('Unit', 'KG');
  await field('Quantity').fill('1');
  await field('Unit price (blank = priced from conditions)').fill('10.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Sales order SO-/ }).waitFor();
  await action('Confirm');
  await page.locator('.alert.error, [role="alert"]').filter({ hasText: /Demo restriction list entry/ }).first().waitFor();
});

await step('costing: a suggestion from the delivered history (price 80.00 over cost 40.00)', async () => {
  await go('/sd/costing');
  const f = page.getByRole('form', { name: 'Quote costing' });
  await f.getByLabel('Material').fill(MATERIAL);
  await f.getByRole('button', { name: 'Suggest' }).click();
  await page.getByRole('status', { name: 'Costing result' }).waitFor();
  const t = await text(page.getByRole('status', { name: 'Costing result' }));
  expect(t.includes('80.00') && t.includes('40.00') && t.includes('ALL_HISTORY'), t);
  expect((await page.getByRole('table', { name: 'Costing history' }).locator('tbody tr').count()) >= 1, 'history shown');
  await page.screenshot({ path: `${SHOTS}/60-costing.png` });
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\n${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
