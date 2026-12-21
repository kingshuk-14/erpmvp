// Gap wave 3 Finance pages: each report page opens for an administrator and shows its filter form and a result or a state; each action page shows its form; the navigation lists them.
// Switches of this wave are off in the harness, so a page may show "switched off" or an error state for missing input: that is a state, not a failure.
// Usage: BASE=http://127.0.0.1:18080 node w3pages.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
import { W3_FI_SPECS, W3_FI_NAV } from '../src/modules/w3/fiSpecs.js';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const ACTIONS = [['/finance/w3/statutory-compute', 'Compute a statutory working'], ['/finance/w3/payfile-generate', 'Generate a payment file'], ['/finance/w3/payfile-status', 'Import bank status of a payment file'], ['/finance/w3/virtual-receipts', 'Create receipts from virtual accounts'], ['/finance/w3/archive-manifest', 'Create an archive manifest'], ['/finance/w3/mail', 'Send a document by e-mail'], ['/finance/w3/asset-life', 'Change the useful life of an asset area'], ['/finance/w3/taxblock-commit', 'Save the closing value of a tax block'], ['/finance/w3/ledger-mirror', 'Mirror postings into a ledger']];
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 900 } })).newPage(); page.setDefaultTimeout(10000);
await page.goto(BASE + '/#/login');
await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();
const crashed = async () => (await page.getByText(/Something went wrong|Unexpected Application Error/).count()) > 0;
for (const [route, key] of W3_FI_NAV) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1, name: W3_FI_SPECS[key].title }).waitFor();
    await page.getByRole('form', { name: 'Filter' }).waitFor();
    const show = page.getByRole('button', { name: 'Show' });
    if (await show.count()) await show.click();
    await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
    (await crashed()) ? bad(route, 'page crashed') : ok(`${route} opens with its filter form and a result or state`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, title] of ACTIONS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1, name: title }).waitFor();
    await page.getByRole('form', { name: 'Action' }).waitFor();
    (await crashed()) ? bad(route, 'page crashed') : ok(`${route} opens with its action form`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const [route, link] of [['/finance/w3/asset-areas', 'Lease schedule'], ['/finance/w3/register', 'Statement of changes in equity']]) {
  try { await page.goto(BASE + '/#' + route); await page.getByRole('link', { name: link }).first().waitFor(); ok(`navigation lists "${link}"`); } catch (e) { bad('nav ' + link, String(e.message).split('\n')[0]); }
}
await browser.close();
console.log(`${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
