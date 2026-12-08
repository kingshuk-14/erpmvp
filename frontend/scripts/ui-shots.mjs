// Captures the UI screenshots listed in docs/UI_GUIDE.md from a running harness (state is the throwaway in-memory demo data; nothing is committed but the PNGs).
//   BASE=http://127.0.0.1:18925 OUT=../docs/ui PLAYWRIGHT_MODULE=/path/to/playwright node scripts/ui-shots.mjs
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const OUT = process.env.OUT ?? '../docs/ui';
const PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = [
  // [file, route, width, height, theme, fullPage]
  ['login-desktop-light', null, 1360, 820, 'light', false],
  ['login-desktop-dark', null, 1360, 820, 'dark', false],
  ['launchpad-desktop-light', '/', 1360, 1000, 'light', true],
  ['launchpad-desktop-dark', '/', 1360, 1000, 'dark', true],
  ['launchpad-tablet-light', '/', 900, 1100, 'light', true],
  ['launchpad-phone-light', '/', 390, 900, 'light', false],
  ['dashboard-executive-desktop-light', '/dashboards', 1360, 1000, 'light', true],
  ['dashboard-executive-desktop-dark', '/dashboards', 1360, 1000, 'dark', true],
  ['dashboard-executive-tablet-light', '/dashboards', 900, 1200, 'light', true],
  ['dashboard-finance-desktop-light', '/dashboards/finance', 1360, 1000, 'light', true],
  ['dashboard-sales-desktop-light', '/dashboards/sales', 1360, 1000, 'light', true],
  ['dashboard-projects-desktop-light', '/dashboards/projects', 1360, 1000, 'light', true],
  ['dashboard-hr-desktop-dark', '/dashboards/hr', 1360, 1000, 'dark', true],
  ['dashboard-procurement-desktop-light', '/dashboards/procurement', 1360, 1000, 'light', true],
  ['list-purchase-orders-desktop-light', '/mm/po', 1360, 800, 'light', false],
  ['list-journal-register-desktop-dark', '/finance/journal', 1360, 800, 'dark', false],
  ['form-payment-run-desktop-light', '/finance/docs/payrun/new', 1360, 800, 'light', false],
  ['form-payment-run-tablet-light', '/finance/docs/payrun/new', 900, 900, 'light', false],
  ['admin-organisation-desktop-light', '/admin/organisation', 1360, 900, 'light', true],
  ['admin-users-tablet-light', '/admin/users', 900, 900, 'light', false],
  ['admin-masterdata-desktop-dark', '/admin/masterdata', 1360, 900, 'dark', false],
  ['finance-overview-desktop-light', '/finance', 1360, 900, 'light', false],
];
const browser = await chromium.launch();
for (const [name, route, w, h, theme, full] of SHOTS) {
  const ctx = await browser.newContext({ viewport: { width: w, height: h }, colorScheme: theme });
  const page = await ctx.newPage();
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').waitFor();
  if (route === null) { await page.waitForTimeout(400); await page.screenshot({ path: `${OUT}/${name}.png` }); await ctx.close(); continue; }
  await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(PW);
  await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor({ state: 'attached' });
  await page.evaluate(([t]) => { localStorage.setItem('alphavyne.ui.company', 'DM01'); localStorage.setItem('alphavyne.ui.theme', t); }, [theme]);
  await page.goto(BASE + '/#' + route); await page.reload();
  await page.waitForTimeout(2200);
  await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
  await page.screenshot({ path: `${OUT}/${name}.png`, fullPage: full });
  console.log('shot', name);
  await ctx.close();
}
await browser.close();
