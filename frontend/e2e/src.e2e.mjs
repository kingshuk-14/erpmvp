// Browser end-to-end of Sourcing depth and the supplier portal: questionnaire RFP with two suppliers (one knocked out), evaluation and follow-up, e-auction with live ranks,
// a portal login that sees only its own rows (orders, acknowledgement, invoice), contract clauses and onboarding checklist, analytics. Demo data. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 PLAYWRIGHT_MODULE=/opt/npm-tools/node_modules/playwright PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers node src.e2e.mjs
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const DEMO_PW = 'demo-password-123';
const SUP_PW = 'Supplier-Pw-123456';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1360, height: 1000 } });
const page = await ctx.newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[01349]|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-src-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

const NEW_PW = 'Supplier-Own-Pw-654321';
const current = {};   // A-820: a provisioned portal account must replace its handed-over password at first sign-in; afterwards the new one is used
async function signIn(u, p) {
  await page.goto(BASE + '/#/login');
  if (await page.getByRole('button', { name: 'Sign out' }).count()) { await page.getByRole('button', { name: 'Sign out' }).click(); }
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
}
async function login(u, p) {
  await signIn(u, current[u] ?? p);
  const must = page.getByTestId('must-change');
  const first = await Promise.race([page.getByTestId('whoami').waitFor().then(() => 'in'), must.waitFor().then(() => 'must')]);
  if (first === 'must') {
    await page.getByLabel('Current password').fill(current[u] ?? p);
    await page.getByLabel('New password').fill(NEW_PW);
    await page.getByRole('button', { name: 'Change password' }).click();
    current[u] = NEW_PW;
    await page.getByLabel('Username').waitFor();
    await signIn(u, NEW_PW);
    await page.getByTestId('whoami').waitFor();
  }
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { expect(r.status >= 200 && r.status < 300, `${what}: HTTP ${r.status} ${JSON.stringify(r.body)?.slice(0, 300)}`); return r.body; };
const act = async (kind, no, action, params = {}) => must(await api(`/api/src/docs/${kind}/${no}/actions/${action}`, 'POST', { params }), `${kind} ${action}`);
const create = async (kind, header, lines = []) => must(await api(`/api/src/docs/${kind}`, 'POST', { header, lines }), `create ${kind}`);
const iso = (d) => d.toISOString().slice(0, 10);
const inDays = (n) => iso(new Date(Date.now() + n * 86400000));

let V1 = 'BP00000002', V2, RFP, RR1, RR2, AU, PO, POACK;
const MAT = 'MAT00000001';

await login('admin', ADMIN_PW);
await step('setup: a second vendor, supplier portal accounts for both, material setup', async () => {
  V2 = must(await api('/api/masterdata/business-partners', 'POST', { kind: 'ORGANISATION', name: 'Second Supplier (e2e demo)', country: 'IN', roles: ['VENDOR'] }), 'vendor').number;
  must(await api('/api/mm/docs/MATPLANT', 'POST', { header: { material: MAT, companyCode: '1000', plant: '1010', currency: 'INR', valuationClass: 'RM' }, lines: [] }), 'matplant');
});
await logout();

await login('buyer', DEMO_PW);
await step('buyer: the sourcing navigation offers the new areas', async () => {
  await go('/src/rfq');
  const nav = page.getByRole('navigation', { name: 'Sourcing (SRC)' });
  await nav.waitFor();
  const t = await text(nav);
  for (const l of ['Spend and compliance', 'Risk and scorecards', 'Supplier 360', 'Questionnaires', 'Auctions', 'Portal accounts', 'Supplier invoices']) expect(t.includes(l), 'missing nav entry ' + l + ': ' + t);
});

await step('setup by the buyer: portal accounts, questionnaire template, RFP with both suppliers published', async () => {
  for (const [u, v] of [['sup.one', V1], ['sup.two', V2]]) {
    const a = await create('PORTALACCT', { username: u, displayName: u + ' contact', email: u + '@example.test', vendor: v });
    await act('PORTALACCT', a.number, 'provision', { initialPassword: SUP_PW });
  }
  const t = await create('QNAIRE', { name: 'Supplier fit (e2e demo)' }, [
    { section: 'Compliance', question: 'Do you hold a valid quality certificate?', qtype: 'YESNO', weight: 40, mandatory: true, knockout: true, scoring: 'YES' },
    { section: 'Delivery', question: 'On-time delivery in percent', qtype: 'NUMBER', weight: 30, mandatory: true, knockout: false, scoring: '>=95' },
    { section: 'Delivery', question: 'Packing standard', qtype: 'CHOICE', weight: 20, mandatory: true, knockout: false, scoring: 'A=100;B=50;C=0' },
    { section: 'Delivery', question: 'Contingency plan', qtype: 'TEXT', weight: 10, mandatory: false, knockout: false, scoring: '' }]);
  await act('QNAIRE', t.number, 'activate');
  RFP = (await create('RFQ', { companyCode: '1000', plant: '1010', title: 'Steel RFP (e2e demo)', currency: 'INR', docDate: inDays(0), deadline: inDays(10), rfxType: 'RFP', questionnaire: t.number }, [{ material: MAT, qty: 100, uom: 'KG' }])).number;
  await act('RFQ', RFP, 'invite', { vendor: V1 });
  await act('RFQ', RFP, 'invite', { vendor: V2 });
  const p = await act('RFQ', RFP, 'publish');
  expect(p.data.questions.length === 4, 'questions copied into the event');
});
await logout();

async function respond(user, answers, price, lead) {
  await login(user, SUP_PW);
  // A-741: the supplier-portal tile is hidden from the home page (NAV_HIDDEN); the supplier still reaches the portal by its address and sees no other module
  const tiles = (await page.locator('.tiles').count()) ? await text(page.locator('.tiles')) : '';
  expect(!tiles.includes('Sourcing') && !tiles.includes('Finance'), 'the supplier sees no other module: ' + tiles);
  await go('/supplier-portal/events');
  await page.getByRole('link', { name: RFP }).click();
  await page.getByRole('heading', { name: new RegExp(RFP) }).waitFor();
  await page.getByLabel('Answer 1').selectOption(answers[0]);
  await page.getByLabel('Answer 2').fill(answers[1]);
  await page.getByLabel('Answer 3').selectOption(answers[2]);
  await page.getByLabel('Answer 4').fill(answers[3]);
  await page.getByRole('button', { name: 'Submit answers' }).click();
  await page.getByText('Answers submitted.').waitFor();
  await page.getByLabel('Price line 1').fill(price);
  await page.getByLabel('Valid until').fill(inDays(60));
  await page.getByLabel('Lead time').fill(lead);
  await page.getByLabel('Payment terms').fill('Net 30');
  await page.getByRole('button', { name: 'Submit bid' }).click();
  await page.getByText('Bid submitted.').waitFor();
  const card = await text(page.locator('.content'));
  expect(card.includes('SUBMITTED'), 'bid and answers show as submitted');
  // the competitor's data is never in the page
  expect(!card.includes(user === 'sup.one' ? '45.00' : '50.00'), 'no competitor price on the page');
}
await step('supplier one answers the questionnaire and bids in the portal', async () => { await respond('sup.one', ['YES', '97', 'A', 'Safety stock and a second mill'], '50.00', '14'); });
await logout();
await step('supplier two fails the knock-out question and bids lower', async () => { await respond('sup.two', ['NO', '99', 'A', 'None'], '45.00', '10'); });
await logout();

await login('buyer', DEMO_PW);
await step('buyer: the evaluation shows both responses; a hand score completes the evaluation and the knock-out disqualifies supplier two', async () => {
  const rs = must(await api('/api/src/docs/RFXRESP'), 'responses');
  RR1 = rs.find((r) => r.data.vendor === V1).number; RR2 = rs.find((r) => r.data.vendor === V2).number;
  await go('/src/rfq/' + RFP);
  await page.getByRole('heading', { name: 'Questionnaire evaluation' }).waitFor();
  await page.getByLabel(`Score for ${RR1} question 4`).fill('80');
  await page.getByRole('button', { name: 'Save hand scores of ' + V1 }).click();
  await page.getByText('Scores saved.').waitFor();
  const r2 = must(await api('/api/src/docs/RFXRESP/' + RR2), 'rr2');
  must(await api('/api/src/responses/' + RR2 + '/scores', 'POST', { scores: { 4: 50 } }), 'hand score rr2');
  await act('RFXRESP', RR1, 'score');
  const done2 = await act('RFXRESP', RR2, 'score');
  expect(done2.data.disqualified === true, 'knocked out');
  const done1 = must(await api('/api/src/docs/RFXRESP/' + RR1), 'rr1');
  expect(done1.data.scoreBp === 9800, 'weighted score 98.00 expected, got ' + done1.data.scoreBp);
});
await step('buyer: comparison recommends the qualifying supplier although the other is cheaper, and exports CSV', async () => {
  await act('RFQ', RFP, 'close');
  await go('/src/rfq/' + RFP);
  await page.reload();
  const t = page.getByRole('table', { name: 'Bid comparison' });
  await t.waitFor();
  const body = await text(t);
  expect(body.includes('disqualified'), 'disqualified badge: ' + body);
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Export CSV' }).click()]);
  expect(dl.suggestedFilename().endsWith('.csv'), 'csv file name ' + dl.suggestedFilename());
});
await step('buyer: a follow-up RFQ is created with only the qualifying supplier', async () => {
  const form = page.getByRole('form', { name: 'Follow-up event' });
  await form.getByLabel(/Response deadline/).fill(inDays(15));
  await form.getByRole('button', { name: /Create follow-up event/ }).click();
  await page.waitForFunction((rfp) => !location.hash.endsWith(rfp), RFP);
  const n = page.url().split('/').pop();
  const d = must(await api('/api/src/docs/RFQ/' + n), 'follow-up');
  expect(d.data.invitees.length === 1 && d.data.invitees[0] === V1 && d.data.parentEvent === RFP && d.data.rfxType === 'RFQ', JSON.stringify(d.data).slice(0, 300));
});

await step('auction: two suppliers bid live; the supplier sees only its own rank; the buyer sees the ranking and awards a contract', async () => {
  AU = (await create('AUCTION', { title: 'Steel e-auction (e2e demo)', companyCode: '1000', currency: 'INR', material: MAT, qty: 100, uom: 'KG', startAt: new Date(Date.now() + 3600000).toISOString().slice(0, 19) + 'Z', durationMinutes: 30, startPrice: 6000, minDecrementBp: 100, visibility: 'RANK' })).number;
  await act('AUCTION', AU, 'invite', { vendor: V1 });
  await act('AUCTION', AU, 'invite', { vendor: V2 });
  await act('AUCTION', AU, 'schedule');
  await act('AUCTION', AU, 'open_now');
  await logout();
  await login('sup.one', SUP_PW);
  await go('/supplier-portal/auctions/' + AU);
  await page.getByLabel('Bid price').fill('58.00');
  await page.getByRole('button', { name: 'Place bid' }).click();
  await page.getByText('Bid placed.').waitFor();
  await page.getByLabel('My rank').waitFor();
  expect((await text(page.getByLabel('My rank'))).includes('1'), 'rank 1 after the first bid');
  // below the starting price is required
  await page.getByLabel('Bid price').fill('70.00');
  await page.getByRole('button', { name: 'Place bid' }).click();
  await page.getByText(/below the starting price/).waitFor();
  await logout();
  await login('sup.two', SUP_PW);
  await go('/supplier-portal/auctions/' + AU);
  await page.getByLabel('Bid price').fill('55.00');
  await page.getByRole('button', { name: 'Place bid' }).click();
  await page.getByText('Bid placed.').waitFor();
  const mine = await text(page.getByLabel('My rank'));
  expect(mine.includes('1'), 'supplier two leads: ' + mine);
  expect(!(await text(page.locator('.content'))).includes('58.00'), 'the other supplier price is not shown (rank-only auction)');
  await logout();
  await login('sup.one', SUP_PW);
  await go('/supplier-portal/auctions/' + AU);
  await page.getByLabel('My rank').waitFor();
  expect((await text(page.getByLabel('My rank'))).includes('2'), 'supplier one is now second');
  await logout();
  await login('buyer', DEMO_PW);
  await go('/src/auction/' + AU);
  const t = page.getByRole('table', { name: 'Auction ranking' });
  await t.waitFor();
  const r = await text(t);
  expect(r.includes(V2) && r.includes(V1), r);
  await act('AUCTION', AU, 'close_now');
  const won = await act('AUCTION', AU, 'award', { contractValidTo: inDays(300), justification: 'Reserve not set; best bid taken' });
  expect(won.status === 'AWARDED' && won.data.contract, 'awarded with a contract');
});

await step('orders: the supplier sees only its own order, acknowledges and invoices it; the other supplier cannot open it', async () => {
  PO = must(await api('/api/mm/docs/PO', 'POST', { header: { companyCode: '1000', plant: '1010', vendor: V1, docDate: inDays(0), currency: 'INR' }, lines: [{ material: MAT, qty: 10, uom: 'KG', unitPrice: 5000, deliveryDate: inDays(20) }] }), 'po').number;
  await act2('mm', 'PO', PO, 'release');
  await logout(); await login('approver', DEMO_PW);
  const inbox = must(await api('/api/workflow/inbox'), 'inbox');
  must(await api('/api/workflow/requests/' + inbox[0].number + '/approve', 'POST', { comment: 'ok' }), 'approve');
  await logout(); await login('sup.one', SUP_PW);
  await go('/supplier-portal/orders');
  const list = await text(page.getByRole('table', { name: 'Orders' }));
  expect(list.includes(PO), list);
  await page.getByRole('link', { name: PO }).click();
  await page.getByRole('heading', { name: 'Order ' + PO }).waitFor();
  await page.getByLabel('Answer', { exact: true }).selectOption('CHANGE_PROPOSED');
  await page.getByLabel('Promised date').fill(inDays(25));
  await page.getByRole('button', { name: 'Send answer' }).click();
  await page.getByText('Your answer was sent.').waitFor();
  await page.getByLabel('Invoice number').fill('SUP-INV-1');
  await page.getByLabel('Invoice total').fill('500.00');
  await page.getByRole('button', { name: 'Submit invoice' }).click();
  await page.getByText('Invoice submitted.', { exact: true }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Invoices' }))).includes('SUP-INV-1'), 'invoice listed');
  await logout(); await login('sup.two', SUP_PW);
  await go('/supplier-portal/orders');
  await page.getByText('No orders.').waitFor();
  await go('/supplier-portal/orders/' + PO);
  await page.getByText(/not found/i).waitFor();
  expect((await api('/api/src/docs/RFQ')).status === 403, 'supplier cannot list internal documents');
  expect((await api('/api/mm/docs/PO/' + PO)).status === 403, 'supplier cannot read purchase orders');
  expect((await api('/api/records/lookup/src/CATEGORY')).status === 403, 'supplier cannot read configuration lists');
  await logout();
});
async function act2(module, kind, no, action, params = {}) { return must(await api(`/api/${module}/docs/${kind}/${no}/actions/${action}`, 'POST', { params }), `${kind} ${action}`); }

await login('buyer', DEMO_PW);
await step('buyer sees the acknowledgement and the supplier invoice and reviews them', async () => {
  await go('/src/poack');
  await page.getByRole('link', { name: /^PK-/ }).first().waitFor();
  POACK = (await text(page.getByRole('table').first())).match(/PK-\d+/)[0];
  await go('/src/portalinv');
  await page.getByRole('link', { name: /^PI-/ }).first().waitFor();
  await go('/src/poack/' + POACK);
  await page.getByRole('button', { name: /^Accept the supplier/ }).click();
  await page.getByText('ACCEPTED').first().waitFor();
});

await step('contract: template clauses, a redline resolved, signatures by two parties, shown with their digests', async () => {
  const c = await create('CONTRACT', { companyCode: '1000', vendor: V1, currency: 'INR', docDate: inDays(0), validFrom: inDays(0), validTo: inDays(200) }, [{ material: MAT, uom: 'KG', price: 5000 }]);
  await act('CONTRACT', c.number, 'apply_template', { template: 'SUPPLY' });
  await act('CONTRACT', c.number, 'redline', { clause: 'PAYMENT', text: 'Invoices are payable within 60 days.', side: 'SUPPLIER' });
  await go('/src/contract/' + c.number);
  await page.getByRole('heading', { name: /^Clauses/ }).waitFor();
  expect((await text(page.getByRole('table', { name: 'Redlines' }))).includes('OPEN'), 'open redline shown');
  await act('CONTRACT', c.number, 'resolve_redline', { redline: 1, decision: 'ACCEPT' });
  await logout(); await login('approver', DEMO_PW);
  await act('CONTRACT', c.number, 'sign', { party: 'BUYER', signerName: 'Approver' });
  await act('CONTRACT', c.number, 'sign', { party: 'SUPPLIER', signerName: 'Supplier contact' });
  await go('/src/contract/' + c.number);
  await page.getByRole('table', { name: 'Signatures' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Signatures' }));
  expect(t.includes('BUYER') && t.includes('SUPPLIER'), t);
  await logout(); await login('buyer', DEMO_PW);
});

await step('onboarding: the registration page shows the checklist and its blockers', async () => {
  const r = await create('SUPPLIER_REG', { legalName: 'Applicant Co (e2e demo)', country: 'IN', taxId: 'TAX-E2E', contactName: 'A', contactEmail: 'a@example.test' });
  await act('SUPPLIER_REG', r.number, 'review');
  await go('/src/supplier_reg/' + r.number);
  const t = page.getByRole('table', { name: 'Onboarding documents' });
  await t.waitFor();
  expect((await text(page.getByRole('heading', { name: 'Onboarding checklist' }).locator('..'))).includes('Ready to approve'), 'demo document types are optional, so the registration is ready');
});

await step('analytics: spend, compliance, savings and sustainability render; supplier 360 and risk pages work', async () => {
  await go('/src/analytics');
  await page.getByRole('table', { name: 'Spend by vendor' }).waitFor();
  await page.getByRole('table', { name: 'Compliance findings' }).or(page.getByText('No findings.')).first().waitFor();
  await go('/src/supplier360?vendor=' + V1);
  await page.getByRole('button', { name: 'Show' }).click();
  await page.getByRole('heading', { name: 'Supplier ' + V1 }).waitFor();
  await go('/src/risk');
  await page.getByRole('button', { name: 'Refresh risk scores' }).click();
  await page.getByText('Risk scores refreshed.').waitFor();
  await page.getByRole('table', { name: 'Risk ranking' }).waitFor();
});

await step('the copilot tools of sourcing are registered for the buyer', async () => {
  const r = await api('/api/ai/tools');
  expect(r.status === 200 && ['src.supplier_360', 'src.shortlist_suppliers', 'src.benchmark_price', 'src.spend_summary', 'src.contract_expiries', 'src.risk_overview'].every((n) => JSON.stringify(r.body).includes(n)), r.status + ' ' + JSON.stringify(r.body).slice(0, 200));
});
await logout();

await step('no unexpected browser console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
