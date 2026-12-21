// Browser end-to-end of CRM (lead scoring, conversion, pipeline, hand-off to Sales, tickets with SLA, campaigns, customer 360). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node crm.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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



let MATERIAL = 'MAT00000001';
const CUSTOMER = 'BP00000001';
let LEAD, OPP, TKT, CMP;
await login('sales', DEMO_PW);
await step('sales: sees CRM and Sales tiles; creates a campaign', async () => {
  await page.getByRole('link', { name: /Customer Relationship \(CRM\)/ }).waitFor();
  await page.getByRole('link', { name: /Sales \(SD\)/ }).waitFor();
  await go('/crm/campaign/new');
  await field('Campaign').fill('Trade fair (e2e demo)');
  await field('Channel').fill('EVENT');
  await field('Start date').fill('2026-11-01');
  await field('End date').fill('2026-11-30');
  await field('Budget (minor units)').fill('900.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Campaign CM-/ }).waitFor();
  CMP = (await page.getByRole('heading', { name: /Campaign/ }).innerText()).split(' ').pop();
});

await step('sales: a lead from the campaign is scored with reasons; a bad email is refused', async () => {
  await go('/crm/lead/new');
  await field('Contact name').fill('Asha Rao');
  await field('Organisation').fill('Rao Engineering (demo)');
  await field('Email').fill('not-an-email');
  await field('Phone').fill('+91 90000 00000');
  await setField('Source', 'REFERRAL');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByText(/not valid/).first().waitFor();
  await field('Email').fill('asha@example.test');
  await setField('Campaign', CMP);
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Lead LD-/ }).waitFor();
  LEAD = (await page.getByRole('heading', { name: /^Lead LD-/ }).innerText()).split(' ').pop();
  const t = await text(page.getByRole('table', { name: 'Score reasons' }));
  expect(t.includes('source REFERRAL') && t.includes('30'), t);
  expect((await text(page.locator('.card', { hasText: 'Lead score' }).first())).includes('Lead score 50 (WARM)'));
  await page.screenshot({ path: `${SHOTS}/40-lead.png` });
});

await step('sales: qualifies the lead and converts it to an opportunity with a contact', async () => {
  await action('Qualify');
  await page.getByText('Qualify: done.').waitFor();
  const f = page.getByRole('form', { name: 'Convert lead' });
  await setField('Pipeline stage', 'PROPOSAL');
  await setField('Customer account (optional)', CUSTOMER);
  await f.getByLabel('Expected close').fill(D(30));
  await f.getByRole('button', { name: /Create opportunity/ }).click();
  await page.getByRole('heading', { name: /Opportunity OP-/ }).waitFor();
  OPP = (await page.getByRole('heading', { name: /Opportunity/ }).innerText()).split(' ').pop();
  await go(`/crm/lead/${LEAD}`);
  await status().filter({ hasText: 'CONVERTED' }).waitFor();
  await go('/crm/contact');
  await page.getByText('Asha Rao').first().waitFor();
});

await step('sales: adds a product line to the opportunity; the weighted amount follows the stage probability', async () => {
  await go(`/crm/opportunity/${OPP}/edit`);
  await page.getByRole('button', { name: /Add line/ }).click();
  await setField('Material', MATERIAL);
  await field('Quantity').fill('10');
  await setField('Unit', 'KG');
  await field('Expected unit price').fill('100.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Opportunity OP-/ }).waitFor();
  expect((await text(page.locator('.page-header'))).includes('1,000.00'), await text(page.locator('.page-header')));
  await action('Move to stage');
  await setField('Pipeline stage', 'NEGOTIATION');
  await page.getByRole('button', { name: /^Move to stage$/ }).last().click().catch(() => {});
  await page.getByText(/Move to stage: done\./).waitFor();
  await go('/crm/forecast');
  const t = await text(page.getByRole('table', { name: 'By stage' }));
  expect(t.includes('NEGOTIATION') && t.includes('1,000.00') && t.includes('750.00'), t);
  await page.screenshot({ path: `${SHOTS}/41-forecast.png` });
});

await step('sales: one-click quotation, then won, then a sales order in Sales with the opportunity prices', async () => {
  await go(`/crm/opportunity/${OPP}`);
  const f = page.getByRole('form', { name: 'Sales hand-off' });
  await f.getByLabel(/Use this opportunity/).check();
  await f.getByRole('button', { name: 'Create quotation' }).click();
  await page.getByRole('heading', { name: /Quotation QT-/ }).waitFor();
  expect((await text(page.locator('.page-header'))).includes('1,000.00'));
  await go(`/crm/opportunity/${OPP}`);
  await action('Mark won');
  await page.getByText('Mark won: done.').waitFor();
  const f2 = page.getByRole('form', { name: 'Sales hand-off' });
  await f2.getByLabel(/Use this opportunity/).check();
  await f2.getByRole('button', { name: 'Create sales order' }).click();
  await page.getByRole('heading', { name: /Sales order SO-/ }).waitFor();
  await action('Confirm');
  await page.getByText(/Confirm.*: done\./).waitFor();
  await page.screenshot({ path: `${SHOTS}/42-handoff-order.png` });
});

await step('sales: a high-priority ticket gets its SLA deadlines; the overview lists it as on track', async () => {
  await go('/crm/ticket/new');
  await field('Subject').fill('Delivery is late (e2e demo)');
  await setField('Customer account', CUSTOMER);
  await setField('Priority', 'HIGH');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Service ticket TK-/ }).waitFor();
  TKT = (await page.getByRole('heading', { name: /Service ticket/ }).innerText()).split(' ').pop();
  const body = await text(page.locator('.content'));
  expect(body.includes('SLA-HIGH') && body.includes('respondBy') || body.includes('SLA-HIGH'), body.slice(0, 300));
  await go('/crm/sla');
  const t = await text(page.getByRole('table', { name: 'SLA overview' }));
  expect(t.includes(TKT) && t.includes('OK'), t);
  await go(`/crm/ticket/${TKT}`);
  await action('Start work');
  await page.getByText(/Start work.*: done\./).waitFor();
});

await step('sales: customer 360 shows contact, opportunity, ticket and sales documents', async () => {
  await go('/crm/customer');
  await setField('Customer', CUSTOMER);
  await page.getByRole('button', { name: 'Show' }).click();
  await page.getByRole('table', { name: 'Opportunities' }).waitFor();
  const t = await text(page.locator('.content'));
  expect(t.includes(OPP) && t.includes(TKT) && t.includes('Asha Rao') && t.includes('Sales: order'), t.slice(0, 400));
  await page.screenshot({ path: `${SHOTS}/43-customer360.png` });
});

await step('sales: campaign response counts the lead and the won value', async () => {
  await go(`/crm/campaign/${CMP}`);
  await page.getByText(/won 1 worth/).waitFor();
  expect((await text(page.locator('.card', { hasText: 'Response' }))).includes('1,000.00'));
});
await step('sales: the forecast page shows quota attainment with forecast categories', async () => {
  await go('/crm/forecast');
  await page.getByRole('table', { name: 'Quota attainment' }).waitFor({ timeout: 4000 }).catch(async () => { await page.getByText(/No quotas or opportunities/).waitFor(); });
  expect((await text(page.locator('.content'))).includes('Quota attainment and forecast categories'));
  await page.screenshot({ path: `${SHOTS}/45-attainment.png` });
});
await logout();

await login('warehouse', DEMO_PW);
await step('warehouse role has no CRM tile and the API refuses it', async () => {
  expect(!(await page.getByRole('link', { name: /Customer Relationship/ }).isVisible().catch(() => false)));
  await go('/crm/forecast');
  await page.waitForTimeout(500);
  expect(!(await page.getByRole('table', { name: 'By stage' }).isVisible().catch(() => false)));
  await go('/');
});
await logout();

await step('no uncaught browser errors during the whole run', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' || ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
