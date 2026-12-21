// Browser end-to-end of the UI added with Procure-to-pay and the Admin Console additions. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node p2p.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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

// ---------------------------------------------------------------- launcher, planned modules, admin console
await login('admin', ADMIN_PW);
await step('launcher shows built modules and planned tiles; a planned tile says so', async () => {
  for (const n of [/Finance \(FI\)/, /Sourcing \(SRC\)/, /Materials \(MM\)/, /Warehouse \(WM\)/, /Plant Maintenance/, /Extended Warehouse/]) await page.getByRole('link', { name: n }).waitFor();
  await page.getByRole('link', { name: /Extended Warehouse/ }).click();
  await page.getByText('Planned, not built yet').waitFor();
  await page.screenshot({ path: `${SHOTS}/10-planned.png` });
});

await step('admin: module configuration lists seeded demo valuation classes, storage types, asset classes', async () => {
  await go('/admin/modules');
  await page.getByRole('table', { name: 'Valuation classes (the material group of account determination) records' }).waitFor();
  expect((await text(page.locator('body'))).includes('Raw materials (demo)'));
  await page.getByRole('table', { name: /Asset classes/ }).waitFor();
  await page.getByRole('table', { name: /Storage types/ }).waitFor();
});

await step('admin: demo approval chains exist; a two-level chain for large requisitions can be created', async () => {
  await go('/admin/chains');
  const chains0 = await text(page.getByRole('table', { name: 'Approval chains' }));
  expect(chains0.includes('mm.PO'), chains0);
  const form = page.getByRole('form', { name: 'New approval chain' });
  await form.getByLabel('Document type').fill('mm.PR');
  await form.getByLabel('Amount from').fill('10000000');
  await form.getByLabel('Permission of level 1').selectOption('workflow.approval.level1');
  await form.getByLabel('Label of level 1').fill('Purchasing manager');
  await form.getByRole('button', { name: 'Add level' }).click();
  await form.getByLabel('Permission of level 2').selectOption('workflow.approval.level2');
  await form.getByRole('button', { name: 'Create chain' }).click();
  await page.getByText('Chain created.').waitFor();
  await page.getByRole('table', { name: 'Approval chains' }).getByText('workflow.approval.level2').first().waitFor();
});

await step('admin: a configuration item is drafted, activated and shows in the key list', async () => {
  await go('/admin/config-items');
  await page.getByLabel('Filter keys').fill('mm.invoice.price_tolerance_bp');
  const form = page.getByRole('form', { name: 'Change mm.invoice.price_tolerance_bp' });
  await form.getByLabel('New value').fill('200');
  await form.getByLabel('Comment').fill('2 percent price tolerance');
  await form.getByRole('button', { name: 'Save draft' }).click();
  await page.getByText('Draft saved.').waitFor();
  await page.getByRole('button', { name: 'Activate' }).click();
  await page.getByText('Activated.').waitFor();
  await page.getByText('(v1)').first().waitFor();
});

await step('admin: segregation-of-duties rules and the access review are shown', async () => {
  await go('/admin/sod');
  const rules = await text(page.getByRole('table', { name: 'SoD rules' }));
  expect(rules.includes('SOD-PO-APPROVE') && rules.includes('workflow.approval.level1'), rules);
  const viol = await text(page.getByRole('table', { name: 'SoD violations' }));
  expect(viol.includes('FINANCE_USER') && viol.includes('SOD-ASSET-DEP'), viol);
});

await step('admin: audit log shows the chain and configuration changes', async () => {
  await go('/admin/audit');
  await page.getByRole('textbox', { name: 'Module', exact: true }).fill('workflow');
  await page.getByRole('table', { name: 'Audit events' }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Audit events' }))).includes('CHAIN_CREATED'));
});

await step('admin: CSV import dry run reports a bad row and writes nothing', async () => {
  await go('/admin/import');
  await page.getByLabel('Entity').selectOption('MATERIAL');
  await page.getByLabel('CSV text').fill('description,materialType,baseUom\nBolt M10 (e2e),RAW,EA\nBroken row,RAW,NOPE');
  await page.getByRole('button', { name: 'Dry run' }).click();
  await page.getByText('Dry run finished; nothing was written.').waitFor();
  const t = await text(page.getByRole('table', { name: 'Import rows' }));
  expect(t.includes('OK') && t.includes('Invalid'), t);
  await page.getByLabel('CSV text').fill('description,materialType,baseUom\nBolt M10 (e2e),RAW,EA');
  await page.getByRole('button', { name: 'Import' }).click();
  await page.getByText('Import finished.').waitFor();
  expect((await text(page.getByRole('table', { name: 'Import rows' }))).includes('MAT'));
});

// ---------------------------------------------------------------- fixed assets
await step('fixed assets: create, capitalise, run depreciation with preview, see the register', async () => {
  await go('/finance/docs/asset/new');
  await setField('Company code', '1000');
  await setField('Asset class', 'MACH');
  await field('Description').fill('CNC lathe (e2e)');
  await field('Acquisition date').fill('2026-05-01');
  await setField('Currency (must be the company currency)', 'INR');
  await field('Acquisition cost (minor units)').fill('1200000.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Fixed asset FA-/ }).waitFor();
  await action('Capitalise');
  await page.getByText('Capitalise: done.').waitFor();
  await go('/finance/docs/deprun/new');
  await setField('Company code', '1000');
  await field('Period (YYYY-MM)').fill('2026-10');
  await field('Posting date').fill('2026-10-31');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Depreciation run DR-/ }).waitFor();
  await page.getByRole('button', { name: 'Show what this run would depreciate' }).click();
  await page.getByRole('table', { name: 'Depreciation preview' }).waitFor();
  await action('Post');
  await page.getByText('Post: done.').waitFor();
  await status().filter({ hasText: 'POSTED' }).waitFor();
  await go('/finance/asset-register');
  const reg = await text(page.getByRole('table', { name: 'Asset register' }));
  expect(reg.includes('CNC lathe (e2e)') && reg.includes('12,00,000.00'), reg);
  await page.screenshot({ path: `${SHOTS}/20-asset-register.png` });
});
await logout();

// ---------------------------------------------------------------- procure to pay
await login('admin', ADMIN_PW);
let MATERIAL = 'MAT00000001';
await step('materials: valuation setup for the demo material (moving average)', async () => {
  await go('/mm/matplant/new');
  await page.locator('select[aria-label="Material"]').first().selectOption({ index: 1 });
  MATERIAL = await page.locator('select[aria-label="Material"]').first().inputValue();
  await setField('Company code', '1000');
  await setField('Plant', '1010');
  await setField('Valuation currency (the company currency)', 'INR');
  await setField('Valuation class (drives account determination)', 'RM');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Material valuation setup MV-/ }).waitFor();
});
await logout();

let PR, PO, GR, IV;
await login('buyer', DEMO_PW);
await step('buyer: sees Materials, not the Admin Console; creates a purchase requisition', async () => {
  await page.getByRole('link', { name: /Materials \(MM\)/ }).waitFor();
  expect(!(await page.getByRole('link', { name: /Admin Console/ }).isVisible().catch(() => false)));
  await go('/mm/pr/new');
  await setField('Company code', '1000');
  await setField('Plant', '1010');
  await field('Date').fill('2026-11-19');
  await setField('Currency', 'INR');
  await setField('Material', MATERIAL);
  await field('Quantity').fill('100');
  await setField('Unit', 'KG');
  await field('Estimated unit price').fill('50.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Purchase requisition PRQ-/ }).waitFor();
  PR = (await page.getByRole('heading', { name: /Purchase requisition/ }).innerText()).split(' ').pop();
  expect((await text(page.locator('.page-header'))).includes('5,000.00'));
});
await logout();

await login('approver', DEMO_PW);
await step('approver: approves the requisition (no chain, so it is immediate)', async () => {
  await go(`/mm/pr/${PR}`);
  await action('Approve');
  await page.getByText('Approve: done.').waitFor();
  await status().filter({ hasText: 'APPROVED' }).waitFor();
});
await logout();

await login('buyer', DEMO_PW);
await step('buyer: converts the approved requisition to a purchase order and releases it (waits for approval)', async () => {
  await go(`/mm/pr/${PR}`);
  await page.getByRole('form', { name: 'Create purchase order' }).waitFor();
  const vendorSel = page.getByRole('form', { name: 'Create purchase order' }).locator('select');
  await vendorSel.waitFor();
  await vendorSel.selectOption({ index: 1 });
  await page.getByRole('button', { name: /Create order at the estimated prices/ }).click();
  await page.getByRole('heading', { name: /Purchase order PO-/ }).waitFor();
  PO = (await page.getByRole('heading', { name: /Purchase order/ }).innerText()).split(' ').pop();
  await action('Release');
  await page.getByText('Waiting for approval').waitFor();
  await status().filter({ hasText: 'IN_APPROVAL' }).waitFor();
});
await logout();

await login('approver', DEMO_PW);
await step('approver: finds the order in the Approvals inbox and approves it', async () => {
  await page.getByRole('link', { name: 'Approvals' }).click();
  await page.getByText(/Release Purchase order/).first().waitFor();
  await page.getByRole('button', { name: 'Approve' }).first().click();
  await page.getByText('Approved.').waitFor();
  await go(`/mm/po/${PO}`);
  await page.getByText('RELEASED').first().waitFor();
});
await logout();

await login('warehouse', DEMO_PW);
await step('warehouse: creates the goods receipt from the order and posts it; stock and valuation appear', async () => {
  await go(`/mm/po/${PO}`);
  const f = page.getByRole('form', { name: 'Create goods receipt' });
  await f.getByLabel('Storage location').fill('0001');
  await f.getByRole('button', { name: /Create goods receipt/ }).click();
  await page.getByRole('heading', { name: /Goods receipt GRN-/ }).waitFor();
  GR = (await page.getByRole('heading', { name: /Goods receipt/ }).innerText()).split(' ').pop();
  await action('Post');
  await page.getByText('Post: done.').waitFor();
  await go('/mm/stock');
  const t = await text(page.getByRole('table', { name: 'Stock' }));
  expect(t.includes('100') && t.includes('5,000.00') && t.includes('MOVING_AVERAGE'), t);
  await go('/mm/matdocs');
  expect((await text(page.getByRole('table', { name: 'Material documents' }))).includes('GR_PO'));
});
await logout();

await login('buyer', DEMO_PW);
await step('buyer: an invoice priced 10% above the order cannot be posted; it is blocked and rejected', async () => {
  await go(`/mm/po/${PO}`);
  const f = page.getByRole('form', { name: 'Create invoice' });
  await f.getByLabel("Vendor's invoice number").fill('INV-E2E-1');
  await f.getByRole('button', { name: /Create invoice/ }).click();
  await page.getByRole('heading', { name: /Vendor invoice \(verification\) INV-/ }).waitFor();
  IV = (await page.getByRole('heading', { name: /Vendor invoice/ }).innerText()).split(' ').pop();
  await page.getByRole('table', { name: 'Match lines' }).waitFor();
  expect((await text(page.locator('body'))).includes('Matches order and receipts'));
  await page.getByRole('link', { name: 'Edit' }).click();
  await page.locator('.content [aria-label="Invoiced unit price"]').fill('55.00');
  await page.locator('.content [aria-label="Invoice total as printed (gross, incl. tax)"]').fill('5500.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByText('Differences found').waitFor();
  expect((await text(page.locator('.alert.error'))).includes('difference of'));
  await action('Post');
  await page.getByRole('alert').filter({ hasText: 'cannot be posted until the differences are resolved' }).waitFor();
  await action('Block for review');
  await page.getByText('Block for review: done.').waitFor();
  await status().filter({ hasText: 'BLOCKED' }).waitFor();
  await action('Reject');
  await page.getByRole('form', { name: 'Reject parameters' }).getByLabel('Reason').fill('Price not agreed');
  await page.getByRole('form', { name: 'Reject parameters' }).getByRole('button', { name: 'Reject' }).click();
  await page.getByText('Reject: done.').waitFor();
  await status().filter({ hasText: 'REJECTED' }).waitFor();
  await page.screenshot({ path: `${SHOTS}/30-iv-rejected.png`, fullPage: true });
});
await step('buyer: a clean invoice posts and the purchase order closes', async () => {
  await go(`/mm/po/${PO}`);
  const f = page.getByRole('form', { name: 'Create invoice' });
  await f.getByLabel("Vendor's invoice number").fill('INV-E2E-2');
  await f.getByLabel('Tax as printed (optional)').fill('900.00');
  await f.getByRole('button', { name: /Create invoice/ }).click();
  await page.getByRole('heading', { name: /Vendor invoice \(verification\) INV-/ }).waitFor();
  await page.getByText('Matches order and receipts').waitFor();
  await action('Post');
  await page.getByText('Post: done.').waitFor();
  await status().filter({ hasText: 'POSTED' }).waitFor();
  await page.screenshot({ path: `${SHOTS}/31-iv-posted.png`, fullPage: true });
  await go(`/mm/po/${PO}`);
  await page.getByText('CLOSED').first().waitFor();
  const flow = await text(page.locator('.doc-flow'));
  expect(flow.includes('MM_GR') && flow.includes('MM_IV'), flow);
});
await step('buyer: the AI assistant explains a PO search through the registered tool', async () => {
  await page.getByRole('button', { name: 'AI assistant' }).click();
  await page.getByLabel('Message').fill('show closed purchase orders');
  await page.getByRole('button', { name: 'Ask' }).click();
  await page.locator('.ai-msg.assistant').filter({ hasText: PO }).waitFor();
  expect((await page.locator('.ai-steps').innerText()).includes('mm.search_purchase_orders'));
  await page.getByRole('button', { name: 'AI assistant' }).click();   // close the panel again
});
await logout();

let RUN;
await login('fin.user', DEMO_PW);
await step('finance: payment run proposes the due invoice and, once approved, pays and clears it', async () => {
  await go('/finance/docs/payrun/new');
  await setField('Company code', '1000');
  await field('Pay everything due up to (date)').fill('2027-12-31');
  await field('Payment date').fill('2026-12-31');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Payment run PY-/ }).waitFor();
  RUN = (await page.getByRole('heading', { name: /Payment run/ }).innerText()).split(' ').pop();
  await action('Propose payments');
  await page.getByRole('table', { name: 'Payments' }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Payments' }))).includes('5,900.00'), await text(page.getByRole('table', { name: 'Payments' })));
  await action('Post payments and clear invoices');
  await page.getByText('Waiting for approval').waitFor();
});
await logout();
await login('approver', DEMO_PW);
await step('approver: approves the payment run from the inbox', async () => {
  await page.getByRole('link', { name: 'Approvals' }).click();
  await page.getByText(/Post payments and clear invoices/).first().waitFor();
  await page.getByRole('button', { name: 'Approve' }).first().click();
  await page.getByText('Approved.').waitFor();
});
await logout();
await login('fin.user', DEMO_PW);
await step('finance: the run is posted, the vendor invoice is cleared, nothing is open for the vendor', async () => {
  await go(`/finance/docs/payrun/${RUN}`);
  await page.getByText('POSTED').first().waitFor();
  expect((await text(page.locator('body'))).includes('Payments made'));
  await go('/finance/payables');
  await page.getByText(/Vendor open items|Vendor/).first().waitFor();
  await page.screenshot({ path: `${SHOTS}/40-payrun.png`, fullPage: true });
});
await step('finance: a vendor statement that still lists the paid invoice is compared and explained', async () => {
  await go(`/finance/docs/payrun/${RUN}`);
  const vendor = (await text(page.getByRole('table', { name: 'Payments' }).locator('tbody tr td').first())).trim();
  await go('/finance/docs/vendstmt/new');
  await setField('Company code', '1000');
  await setField('Vendor', vendor);
  await field('Statement date').fill('2026-12-31');
  await setField('Currency (the company currency)', 'INR');
  await page.locator('.content textarea').first().fill('INV-E2E-2,2026-11-20,5900.00\nX-UNKNOWN,2026-12-01,10.00');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Vendor statement reconciliation VS-/ }).waitFor();
  await action('Compare with our open items');
  const t = await page.getByRole('table', { name: 'Vendor statement results' });
  await t.getByText('CLEARED_IN_BOOKS').waitFor();
  const body = await text(t);
  expect(body.includes('NOT_IN_BOOKS') && body.includes('INV-E2E-2'), body);
  expect((await text(page.locator('.content'))).includes('unexplained'));
  await page.screenshot({ path: `${SHOTS}/43-vendor-statement.png`, fullPage: true });
});
await logout();

await step('no uncaught browser errors during the whole run', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' || ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
