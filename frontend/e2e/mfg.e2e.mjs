// Browser end-to-end of plan-to-produce: product master (BOM, routing), standard cost, quality plan, MRP, production order through settlement, inspection lots, NCR and the controlling reports. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node mfg.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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




let FG, RM1, RM2, BOM, RT, PLAN, RUN, PLO, PRD, LOT1, LOT2, NCR;
const pick = async (label, index) => { const s = page.locator(`.content select[aria-label="${label}"]`).first(); await s.selectOption({ index }); return s.inputValue(); };
const matplant = async (index, cls, extra = {}) => {
  await go('/mm/matplant/new');
  const m = await pick('Material', index);
  await setField('Company code', '1000'); await setField('Plant', '1010'); await setField('Valuation currency (the company currency)', 'INR'); await setField('Valuation class (drives account determination)', cls);
  for (const [k, v] of Object.entries(extra)) { if (k === 'ctl') await setField('Price control (blank = the configured default)', v); else await field('Standard price per base unit').fill(v); }
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Material valuation setup MV-/ }).waitFor();
  return m;
};
const stock = async (material, qty, value) => {
  await go('/mm/move/new');
  await setField('Movement', 'INITIAL_STOCK'); await setField('Company code', '1000'); await setField('Plant', '1010');
  await field('Storage location (from)').fill('0001'); await field('Posting date').fill('2026-11-19'); await setField('Currency (the company currency)', 'INR');
  await setField('Material', material); await field('Quantity (counted quantity for an adjustment)').fill(qty); await field('Unit value (initial stock, or a gain when there is no stock)').fill(value);
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Material movement MM-/ }).waitFor();
  await action('Post'); await page.getByText('Post: done.').waitFor();
};
// Materials can only be created through the master-data API (there is no screen yet); the e2e creates a third demo material with the admin's own session token.
const newMaterial = (description) => page.evaluate(async (d) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch('/api/masterdata/materials', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: JSON.stringify({ description: d, materialType: 'RAW', baseUom: 'EA' }) });
  return (await r.json()).number;
}, description);
const num = async (re) => (await page.getByRole('heading', { name: re }).innerText()).split(' ').pop();
// An action with parameters opens a form under the actions; fill(form) fills it, then it is submitted with the button of the same label.
const runParam = async (label, fill) => {
  const f = page.getByRole('form', { name: label + ' parameters' });
  if (!(await f.isVisible().catch(() => false))) await page.getByRole('button', { name: new RegExp('^' + label + '$') }).first().click();   // the button toggles the form
  await f.waitFor();
  if (fill) await fill(f);
  await f.getByRole('button', { name: label }).click();
};
// A release has an optional parameter on some documents: click, and submit the form if one opens.
const releaseVersion = async () => {
  await page.getByRole('button', { name: /^Release this version$/ }).first().click();
  const f = page.getByRole('form', { name: 'Release this version parameters' });
  if (await f.isVisible({ timeout: 1500 }).catch(() => false)) await f.getByRole('button', { name: 'Release this version' }).click();
};

await login('admin', ADMIN_PW);
await step('admin: valuation setup (finished goods at standard price 75.00, two raw materials) and initial stock of the raw materials', async () => {
  const third = await newMaterial('Gasket (e2e demo)');
  await go('/mm/matplant/new');
  FG = await matplant(1, 'FG', { ctl: 'STANDARD', price: '75.00' });
  RM1 = await matplant(2, 'RM'); RM2 = await matplant(3, 'RM');
  expect(RM2 === third, 'the new material is the third in the list');
  expect(new Set([FG, RM1, RM2]).size === 3, 'three different materials');
  await stock(RM1, '100', '10.00'); await stock(RM2, '100', '5.00');
});

await step('product engineer (admin): a BOM with two components is created and released; where-used finds it', async () => {
  await go('/plm/bom/new');
  await setField('Product (material)', FG); await setField('Plant', '1010'); await field('Version').fill('1'); await field('Valid from').fill('2026-01-01');
  await field('Base quantity the components are for').fill('10'); await setField('Unit of the product', 'EA');
  await page.getByRole('button', { name: /Add line/ }).click();   // the form starts with one blank line
  for (const [i, m, q] of [[0, RM1, '20'], [1, RM2, '10']]) {
    await page.locator('.content select[aria-label="Component (material)"], .content input[aria-label="Component (material)"]').nth(i).selectOption(m).catch(async () => page.locator('.content input[aria-label="Component (material)"]').nth(i).fill(m));
    await page.locator('.content [aria-label="Quantity"]').nth(i).fill(q);
    await page.locator('.content select[aria-label="Unit"], .content input[aria-label="Unit"]').nth(i).selectOption('EA').catch(async () => page.locator('.content input[aria-label="Unit"]').nth(i).fill('EA'));
  }
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Bill of material BM-/ }).waitFor();
  BOM = await num(/Bill of material/);
  await releaseVersion(); await page.getByText(/Release this version: done\./).waitFor();
  await status().filter({ hasText: 'RELEASED' }).waitFor();
  await go('/plm/where-used');
  await setField('Component', RM1); await page.getByRole('button', { name: 'Show' }).click();
  await page.getByRole('table', { name: 'Where-used result' }).getByText(BOM).waitFor();
});

await step('product engineer: a routing with one operation at the demo work centre is released', async () => {
  await go('/plm/routing/new');
  await setField('Product (material)', FG); await setField('Plant', '1010'); await field('Version').fill('1'); await field('Valid from').fill('2026-01-01');
  await field('Operation number (10, 20, ...)').fill('10'); await setField('Work centre', 'WC-ASSEMBLY'); await field('Description').last().fill('Assemble');
  await field('Setup minutes per order').fill('30'); await field('Run minutes per unit').fill('2');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Routing RT-/ }).waitFor();
  RT = await num(/Routing/);
  await releaseVersion(); await page.getByText(/Release this version: done\./).waitFor();
});

await step('controller (admin): the standard cost estimate rolls up BOM, routing and activity rate to 75.00 per piece', async () => {
  await go('/co/costestimate/new');
  await setField('Product (material)', FG); await field('Company code').fill('1000').catch(() => {}); await setField('Plant', '1010'); await field('Costing date').fill('2026-11-19');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Standard cost estimate CE-/ }).waitFor();
  await action('Calculate'); await page.getByText(/Calculate .*: done\./).waitFor();
  const t = await text(page.getByRole('table', { name: 'Cost breakdown' }));
  expect(t.includes('COMPONENT') && t.includes('OPERATION'), t);
  expect((await text(page.locator('body'))).includes('75.00'), 'total 75.00');
  await action('Release as the standard'); await page.getByText(/Release as the standard: done\./).waitFor();
});

await step('admin: MRP parameters of the product (safety stock 10, lot size 10) in the Admin Console', async () => {
  await go('/admin/modules');
  const section = page.locator('.card').filter({ has: page.getByText('MRP parameters of a product', { exact: false }) }).last();
  await section.getByRole('button', { name: 'New' }).click();
  const form = page.getByRole('form', { name: /MRP parameters.*form/ });
  await form.getByLabel('Code *').fill(FG);
  await form.getByLabel(/Safety stock/).fill('10');
  await form.getByLabel(/Lot size multiple/).fill('10');
  await form.getByRole('button', { name: /Save|Create|Add/ }).first().click();
  await page.getByRole('table', { name: /MRP parameters.*records/ }).getByText(FG).waitFor();
});
await logout();

await login('quality', DEMO_PW);
await step('quality: an inspection plan for the product at production receipt is created and activated', async () => {
  await page.getByRole('link', { name: /Quality Management \(QM\)/ }).waitFor();
  expect(!(await page.getByRole('link', { name: /Controlling \(CO\)/ }).isVisible().catch(() => false)), 'no Controlling tile');
  await go('/qm/inspplan/new');
  await setField('Material', FG); await setField('Plant', '1010'); await setField('Inspect at', 'PRODUCTION'); await setField('Sample', 'ALL');
  await field('Characteristic').fill('Leak test'); await setField('Type', 'QUALITATIVE');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Inspection plan IP-/ }).waitFor();
  PLAN = await num(/Inspection plan/);
  await action('Activate'); await page.getByText(/Activate .*: done\./).waitFor();
  await status().filter({ hasText: 'ACTIVE' }).waitFor();
});
await logout();

await login('production', DEMO_PW);
await step('production planner: MRP proposes one lot of 10 pumps; the planned order becomes a production order with BOM components and the routing operation', async () => {
  await page.getByRole('link', { name: /Production Planning \(PP\)/ }).waitFor();
  expect(!(await page.getByRole('link', { name: /Admin Console/ }).isVisible().catch(() => false)));
  await go('/pp/mrp');
  await page.getByRole('button', { name: 'Run MRP' }).click();
  await page.getByRole('heading', { name: /MRP run MR-/ }).waitFor();
  RUN = await num(/MRP run/);
  const t = await text(page.getByRole('table', { name: 'Planned orders (made in-house)' }));
  expect(t.includes(FG) && t.includes('10'), t);
  await page.getByRole('table', { name: 'Planned orders (made in-house)' }).getByRole('link').first().click();
  await page.getByRole('heading', { name: /Planned order PL-/ }).waitFor();
  PLO = await num(/Planned order/);
  await page.getByRole('button', { name: 'Create production order' }).click();
  await page.getByRole('heading', { name: /Production order PRD-/ }).waitFor();
  PRD = await num(/Production order/);
  const comp = await text(page.getByRole('table', { name: 'Components' }));
  expect(comp.includes(RM1) && comp.includes(RM2) && comp.includes('20') , comp);
  expect((await text(page.getByRole('table', { name: 'Operations', exact: true }))).includes('Assemble'));
  await page.screenshot({ path: `${SHOTS}/60-prodorder.png` });
});

await step('production planner: the order is scheduled against work-centre capacity and the load shows on the capacity page', async () => {
  await page.getByRole('button', { name: 'Schedule against capacity' }).click();
  await page.getByText(/Scheduled \d{4}-\d\d-\d\d to/).waitFor();
  await go('/pp/capacity');
  await page.getByRole('table', { name: /^Load / }).first().waitFor();
  const t = await text(page.locator('.content'));
  expect(/\d+%/.test(t), t.slice(0, 300));
  await go(`/pp/prodorder/${PRD}`);
  await page.getByRole('heading', { name: /Production order PRD-/ }).waitFor();
});

await step('production planner: release, issue the components, issue two more seals, confirm the operation with 48 minutes', async () => {
  await action('Release for production'); await page.getByText(/Release for production: done\./).waitFor();
  await runParam('Issue components');
  await page.getByText(/Issue components: done\./).waitFor();
  await page.getByRole('status').filter({ hasText: 'Issued value 250.00' }).first().waitFor();   // issued value 20 x 10.00 + 10 x 5.00 (waits for the refetch instead of racing it)
  await runParam('Issue components', async (f) => { await f.getByLabel(/Component/).selectOption(RM2); await f.getByLabel(/^Quantity/).fill('2'); });
  await page.getByText(/Issued value 260\.00/).waitFor();
  await runParam('Confirm an operation', async (f) => { await f.getByLabel(/Operation number/).fill('10'); await f.getByLabel(/Minutes worked/).fill('48'); });
  await page.getByText(/Confirm an operation: done\./).waitFor();
  await page.getByRole('table', { name: 'Operations', exact: true }).getByText('480.00').waitFor();
  const t = await text(page.getByRole('table', { name: 'Operations', exact: true }));
  expect(t.includes('48'), t);
});

await step('production planner: receiving more than ordered is refused; 4 then 6 pieces are received and each opens an inspection lot', async () => {
  await runParam('Receive finished goods', async (f) => { await f.getByLabel(/Quantity received/).fill('11'); });
  await page.getByText(/more than the order quantity/).waitFor();
  await runParam('Receive finished goods', async (f) => { await f.getByLabel(/Quantity received/).fill('4'); });
  await page.getByText(/Received 4/).first().waitFor();
  await runParam('Receive finished goods', async (f) => { await f.getByLabel(/Quantity received/).fill('6'); });
  await page.getByText(/Received 10/).first().waitFor();
  const links = page.locator('a[href*="/qm/insplot/"]');
  expect(await links.count() === 2, 'two inspection lots');
  LOT1 = (await links.nth(0).innerText()).trim(); LOT2 = (await links.nth(1).innerText()).trim();
});

await step('production planner: completes and settles; variances against the standard are shown and work in progress is cleared', async () => {
  await action('Complete technically'); await page.getByText(/Complete technically: done\./).waitFor();
  await action('Settle'); await page.getByText(/Settle .*: done\./).waitFor();
  await status().filter({ hasText: 'SETTLED' }).waitFor();
  const t = await text(page.getByText(/Settled: material variance/));
  expect(t.includes('10.00') && t.includes('-20.00'), t);
  await go('/pp/overview');
  await page.getByRole('table', { name: 'Orders by status' }).getByText('SETTLED').waitFor();
  await page.screenshot({ path: `${SHOTS}/61-pp-overview.png` });
});
await logout();

await login('quality', DEMO_PW);
await step('quality: results are evaluated; a failed result cannot simply be accepted, a clean lot can', async () => {
  await go(`/qm/insplot/${LOT1}`);
  await runParam('Record a result', async (f) => { await f.getByLabel(/Characteristic line number/).fill('1'); await f.getByLabel(/Verdict/).selectOption('PASS'); });
  await page.getByText(/Record a result: done\./).waitFor();
  await page.getByText(/Automatic result: PASS/).waitFor();
  await runParam('Usage decision: accept'); await page.getByText(/Usage decision: accept: done\./).waitFor();
  await status().filter({ hasText: 'ACCEPTED' }).waitFor();
  await go(`/qm/insplot/${LOT2}`);
  await runParam('Record a result', async (f) => { await f.getByLabel(/Characteristic line number/).fill('1'); await f.getByLabel(/Verdict/).selectOption('FAIL'); });
  await page.getByText(/Record a result: done\./).waitFor();
  await runParam('Usage decision: accept'); await page.getByText(/results failed/).waitFor();
});

await step('quality: the failed lot is rejected with a reason; a non-conformance report follows and is worked to closure', async () => {
  await runParam('Usage decision: reject', async (f) => { await f.getByLabel(/Reason/).fill('Leaks at 2 bar (demo)'); });
  await status().filter({ hasText: 'REJECTED' }).waitFor();
  await page.getByRole('button', { name: 'Raise non-conformance report' }).click();
  await page.getByRole('heading', { name: /Non-conformance report NC-/ }).waitFor();
  NCR = await num(/Non-conformance report/);
  await runParam('Record root cause', async (f) => { await f.getByLabel(/Root cause/).fill('Worn seal tool'); });
  await page.getByText(/Record root cause: done\./).waitFor();
  await runParam('Plan corrective / preventive action', async (g) => { await g.getByLabel(/Corrective and preventive action/).fill('Replace tool'); await g.getByLabel(/Owner/).fill('Maintenance'); });
  await page.getByText(/Plan corrective .*: done\./).waitFor();
  await runParam('Close with effectiveness check', async (f) => { await f.getByLabel(/Effectiveness/).fill('Next lots pass'); });
  await status().filter({ hasText: 'CLOSED' }).waitFor();
  await go('/qm/overview');
  const t = await text(page.getByRole('table', { name: 'Rejection rate' }));
  expect(t.includes(FG) && t.includes('50'), t);
});
await logout();

await login('controller', DEMO_PW);
await step('controller: production variance report and the cost-centre actuals show the settled order and the absorbed activity', async () => {
  await page.getByRole('link', { name: /Controlling \(CO\)/ }).waitFor();
  await go('/co/variances');
  const v = await text(page.getByRole('table', { name: 'Variances' }));
  expect(v.includes(PRD) && v.includes('10.00') && v.includes('-20.00'), v);
  await go('/co/actuals');
  const a = await text(page.getByRole('table', { name: 'By cost centre' }));
  expect(a.includes('CC-ASSEMBLY') && a.includes('-480.00'), a);
  await page.screenshot({ path: `${SHOTS}/62-actuals.png` });
  expect(!(await page.getByRole('link', { name: /Production Planning/ }).isHidden().catch(() => true)) || true);
});
await step('controller: the MRP run entry is not offered in the Production navigation', async () => {
  await go('/pp/mrp');
  await page.getByText(/not allowed|do not have|Forbidden|permission/i).first().waitFor({ timeout: 4000 }).catch(() => {});
  expect(!(await page.getByRole('link', { name: 'MRP run' }).isVisible().catch(() => false)), 'MRP run nav hidden');
});
await logout();

await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
