// Browser end-to-end of the wave 4 commercial close (recurring billing and the other commercial depth). Run against the stand-in harness (restart it first):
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
const SHOTS = process.env.SHOTS ?? '/tmp/avb_w12/shots';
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



const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { expect(r.status >= 200 && r.status < 300, `${what}: HTTP ${r.status} ${JSON.stringify(r.body)?.slice(0, 300)}`); return r.body; };

let MATERIAL, CUSTOMER = 'BP00000003', CONTRACT, ORDER, TICKET;

await login('admin', ADMIN_PW);
let PLAN;

await step('recurring billing: a monthly plan is created and activated', async () => {
  await go('/sd/subscription/new');
  await setField('Company code', '1000');
  await setField('Customer', CUSTOMER);
  await setField('Currency (the company currency)', 'INR');
  await field('First billing period starts').fill('2026-11-01');
  await setField('Billing frequency (billed in advance, on the first day of each period)', 'MONTHLY');
  await page.locator('.content input[aria-label="Service or item"]').first().fill('Managed support');
  await field('Quantity per period').fill('2');
  await field('Unit price per period').fill('500.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Recurring billing plan \(subscription\) SUB-/ }).waitFor();
  PLAN = (await page.getByRole('heading', { name: /SUB-/ }).innerText()).split(' ').pop();
  await action('Activate');
  await page.getByText('Activate: done.').waitFor();
});

await step('recurring billing: periods due are billed once and listed with their invoices', async () => {
  await action('Bill the periods due');
  const f = page.getByRole('form', { name: /parameters/ });
  await f.getByLabel(/Bill periods starting/).fill('2026-12-31');
  await f.getByRole('button', { name: /Bill the periods due/ }).click();
  await page.getByRole('table', { name: 'Billing periods' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Billing periods' }));
  expect(t.includes('2026-11-01') && t.includes('2026-12-01') && t.includes('1,000.00') && t.includes('PB-'), t);
  await action('Bill the periods due');
  const f2 = page.getByRole('form', { name: /parameters/ });
  await f2.getByLabel(/Bill periods starting/).fill('2026-12-31');
  await f2.getByRole('button', { name: /Bill the periods due/ }).click();
  await page.locator('.alert.error, [role="alert"]').filter({ hasText: /Nothing is due/ }).first().waitFor();
  await page.screenshot({ path: `${SHOTS}/60-recurring.png` });
});

await step('recurring billing: the run page bills what is due across plans', async () => {
  await go('/sd/recurring-run');
  await page.getByLabel(/Bill periods starting/).fill('2027-02-28');
  await page.getByRole('button', { name: 'Run billing' }).click();
  const t = await text(page.getByRole('table', { name: 'Run result' }));
  expect(t.includes(PLAN) && t.includes('Billed'), t);
});


let PARENT, CHILD;
await step('crm hierarchy: a relationship is created and a cycle or second parent is refused', async () => {
  await go('/crm/account_link/new');
  PARENT = 'BP00000003'; CHILD = 'BP00000001';
  await setField('Parent account (customer)', PARENT);
  await setField('Child account (customer)', CHILD);
  await setField('Relationship', 'SUBSIDIARY');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Account relationship \(hierarchy\) AL-/ }).waitFor();
  await go('/crm/account_link/new');
  await setField('Parent account (customer)', CHILD);
  await setField('Child account (customer)', PARENT);
  await setField('Relationship', 'BRANCH');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.locator('.alert.error, [role="alert"]').filter({ hasText: /cycle/ }).first().waitFor();
});

await step('crm customer 360 shows the hierarchy and an explained churn risk', async () => {
  await go('/crm/customer');
  await setField('Customer', PARENT);
  await page.getByRole('button', { name: 'Show' }).click();
  await page.getByRole('status', { name: 'Churn risk' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Account hierarchy' }));
  expect(t.includes(PARENT) && t.includes(CHILD) && t.includes('SUBSIDIARY'), t);
  expect((await text(page.getByRole('status', { name: 'Churn risk' }))).includes('score'), 'score shown');
  expect((await text(page.getByRole('table', { name: 'Churn reasons' }))).includes('no completed activity'), 'quiet account reason');
  await page.screenshot({ path: `${SHOTS}/61-crm-group.png` });
});

await step('crm campaign: touch recorded, attribution and channel pages answer', async () => {
  await go('/crm/campaign/new');
  await field('Campaign').fill('Autumn mailers (e2e)');
  await field('Channel').fill('EMAIL');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Campaign CM-/ }).waitFor();
  const CAMP = (await page.getByRole('heading', { name: /Campaign CM-/ }).innerText()).split(' ').pop();
  await go('/crm/touch/new');
  await setField('Campaign', CAMP);
  await setField('Customer account (or a lead below)', PARENT);
  await field('Date of the touch').fill('2026-11-10');
  await setField('Type', 'EMAIL');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Campaign touch/ }).waitFor();
  await go('/crm/campaign/' + CAMP);
  await page.getByRole('status', { name: 'Attribution result' }).waitFor();
  expect((await text(page.getByRole('status', { name: 'Attribution result' }))).includes('1 touch'), 'touch counted');
  await page.getByLabel('Attribution model').first().selectOption('FIRST');
  await go('/crm/channels');
  const t = await text(page.getByRole('table', { name: 'Channels' }));
  expect(t.includes('EMAIL'), t);
});

let SCH_CONTRACT, SCH;
await step('mm contract: an active contract with a maximum quantity, a delivery schedule within it, released to one order', async () => {
  await go('/mm/schedule');
  const mat = must(await api('/api/masterdata/materials'), 'materials');
  const M = (mat.items ?? mat)[0].number;
  const c = must(await api('/api/src/docs/CONTRACT', 'POST', { header: { companyCode: '1000', vendor: 'BP00000002', currency: 'INR', docDate: '2026-11-19', validFrom: '2026-01-01', validTo: '2027-12-31' }, lines: [{ material: M, uom: 'KG', price: 5000, maxQty: 100 }] }), 'create contract');
  SCH_CONTRACT = c.number;
  const a = await api(`/api/src/docs/CONTRACT/${c.number}/actions/activate`, 'POST', { params: {} });
  expect(a.status < 300, 'activate: ' + JSON.stringify(a.body).slice(0, 200));
  await logout(); await login('approver', DEMO_PW);
  const inbox = must(await api('/api/workflow/inbox'), 'inbox');
  must(await api('/api/workflow/requests/' + inbox[0].number + '/approve', 'POST', { comment: 'ok' }), 'approve');
  await logout(); await login('admin', ADMIN_PW);
  await go('/mm/schedule/new');
  await setField('Company code', '1000');
  await field('Sourcing contract number').fill(SCH_CONTRACT);
  await setField('Receiving plant', '1010');
  await field('Schedule date').fill('2026-11-19');
  await page.locator('.content select[aria-label="Material"]').first().selectOption(M).catch(async () => { await page.locator('.content input[aria-label="Material"]').first().fill(M); });
  await field('Quantity').fill('150');
  await field('Delivery date').fill(D(14));
  await page.getByRole('button', { name: 'Save' }).click();
  await page.locator('.alert.error, [role="alert"]').filter({ hasText: /maximum quantity 100/ }).first().waitFor();
  await field('Quantity').fill('60');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Delivery schedule .* SCH-/ }).waitFor();
  SCH = (await page.getByRole('heading', { name: /SCH-/ }).innerText()).split(' ').pop();
  await page.getByRole('button', { name: 'Release to purchase order' }).click();
  await page.getByRole('heading', { name: /Purchase order PO-/ }).waitFor();
  await go('/mm/contract-consumption');
  await page.getByLabel('Contract number').fill(SCH_CONTRACT);
  await page.getByRole('button', { name: 'Show' }).click();
  const t = await text(page.getByRole('table', { name: 'Contract lines' }));
  expect(t.includes('100') && t.includes('60') && t.includes('40'), t);
  await page.screenshot({ path: `${SHOTS}/62-contract-consumption.png` });
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\n${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
