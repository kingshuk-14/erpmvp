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
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 404|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = async (path) => { await page.goto(BASE + '/#/pp/overview'); await page.goto(BASE + '/#' + path); };   // bounce so the page remounts and re-reads data written through the API
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
// WP-16: parked-module banner per module page (driven by the module.parked list), amber states, dead navigation.
//   BASE=http://127.0.0.1:18080 node parked.e2e.mjs
const BANNER = 'Not part of your pilot \u2014 schema retained, no support';
await step('sign in as admin', async () => { await login('admin', ADMIN_PW); });
await step('the server publishes the parked list', async () => {
  const r = must(await api('/api/platform/parked-modules'), 'parked-modules');
  expect(['ewm', 'tm', 'pm', 'plm', 'wm'].every((m) => r.modules.includes(m)) && !r.modules.includes('pp') && !r.modules.includes('qm'), JSON.stringify(r));   // PP and QM were un-parked in wave 9b
  expect(r.message.startsWith('Not part of your pilot'), r.message);
});
for (const m of ['pm', 'plm', 'wm']) {
  await step(`banner on a ${m.toUpperCase()} page`, async () => {
    await page.goto(BASE + `/#/${m}`);
    await page.getByTestId('parked-banner').waitFor();
    expect((await text(page.getByTestId('parked-banner'))).includes(BANNER), 'banner text');
  });
}
for (const m of ['ewm', 'tm']) {
  await step(`banner on the planned ${m.toUpperCase()} page`, async () => {
    await page.goto(BASE + `/#/planned/${m}`);
    await page.getByTestId('parked-banner').waitFor();
  });
}
for (const m of ['mm', 'sd', 'hcm', 'crm', 'pp', 'qm']) {   // pp, qm: un-parked in wave 9b
  await step(`no banner on ${m.toUpperCase()} (not parked)`, async () => {
    await page.goto(BASE + `/#/${m}`);
    await page.locator('.app-shell').waitFor();
    await page.waitForTimeout(400);
    expect((await page.getByTestId('parked-banner').count()) === 0, 'banner on a pilot module');
  });
}
await step('banner disappears when the flag is removed from the list, and PP can be parked again by listing it', async () => {
  await page.route('**/api/platform/parked-modules', (r) => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ modules: ['pm'], message: BANNER, hiddenNavigation: [] }) }));
  await page.goto(BASE + '/#/pp'); await page.locator('.app-shell').waitFor(); await page.waitForTimeout(400);
  expect((await page.getByTestId('parked-banner').count()) === 0, 'PP banner still shown after removal');
  await page.goto(BASE + '/#/pm'); await page.getByTestId('parked-banner').waitFor();
  await page.unroute('**/api/platform/parked-modules');
  await page.route('**/api/platform/parked-modules', (r) => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ modules: ['pp', 'qm'], message: BANNER, hiddenNavigation: [] }) }));
  await page.goto(BASE + '/#/pp'); await page.getByTestId('parked-banner').waitFor();
  await page.unroute('**/api/platform/parked-modules');
});
await step('launcher marks parked modules and offers no dead entries', async () => {
  await page.goto(BASE + '/#/');
  await page.locator('.launchpad .tiles').first().waitFor();
  await page.getByText('Not in pilot').first().waitFor();   // the parked-module list loads after the tiles
  const t = await text(page.locator('.launchpad'));
  expect(/Not in pilot/.test(t), t.slice(0, 200));
});
await step('dead navigation is hidden: career sites and outbound requests', async () => {
  await page.goto(BASE + '/#/hcm/me');
  await page.locator('nav .nav-link').first().waitFor();
  const navBox = page.locator('nav[aria-label^="Human Capital"]');
  await page.getByRole('link', { name: 'Employees', exact: true }).first().waitFor();
  // the parked-module list arrives after the first render of the navigation: wait until the dead entries are gone (they must disappear, not merely be absent at some moment)
  await page.waitForFunction(() => !/Career sites/.test(document.querySelector('nav[aria-label^="Human Capital"]')?.textContent ?? ''), null, { timeout: 8000 }).catch(() => {});
  const nav = await text(navBox);
  expect(!/Career sites/.test(nav) && !/Outbound requests/.test(nav), nav.slice(0, 300));
  expect(/Employees/.test(nav), 'ordinary entries stay');
});
await step('a tax request shows an amber NOT_CONFIGURED state with A-17', async () => {
  const r = must(await api('/api/finance/docs/TAXREQ', 'POST', { header: { providerKind: 'EINVOICE', operation: 'SUBMIT', companyCode: '1000' }, lines: [] }), 'create TAXREQ');
  await page.goto(BASE + `/#/finance/docs/taxreq/${r.number}`);
  const a = page.locator('.amber-state').first();
  await a.waitFor();
  const t = await text(a);
  expect(/Not configured/.test(t) && /A-17/.test(t) && /no reference number/i.test(t), t);
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' | ')); });
await browser.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
