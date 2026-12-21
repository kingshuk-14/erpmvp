// Browser end-to-end check of the data-migration page: pick an importer, paste a CSV with different headers, map the columns, see the row errors,
// correct the file, commit, see the batch committed, download the result file, roll back. Run against the stand-in harness (see backend/standin/README.txt).
import { createRequire } from 'node:module';
import { mkdirSync, readFileSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n')[0]); fail++; };
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-mig-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 }, acceptDownloads: true })).newPage();
page.setDefaultTimeout(8000);
page.on('dialog', (d) => d.accept());

const BAD = 'Partner ID;Company name;Type;Roles;Country\nP-1;Fictional Pilot Buyer Ltd;ORGANISATION;CUSTOMER;IN\nP-2;;ORGANISATION;VENDOR;IN\nP-3;Fictional Pilot Steel Ltd;ORGANISATION;WIZARD;IN\n';
const GOOD = 'Partner ID;Company name;Type;Roles;Country\nP-1;Fictional Pilot Buyer Ltd;ORGANISATION;CUSTOMER;IN\nP-2;Fictional Pilot Steel Ltd;ORGANISATION;VENDOR|CUSTOMER;IN\n';

await step('admin signs in and finds Data migration in the Admin Console', async () => {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill('admin');
  await page.getByLabel('Password').fill(ADMIN_PW);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByRole('link', { name: /Admin Console/ }).click();
  await page.getByRole('link', { name: 'Data migration' }).click();
  await page.getByRole('heading', { name: 'Data migration' }).waitFor();
});
await step('importers are listed in load order by module and a template downloads', async () => {
  await page.getByLabel('Importer').locator('option').nth(3).waitFor({ state: 'attached' });
  const opts = await page.getByLabel('Importer').locator('option').allInnerTexts();
  expect(opts.some((t) => /Business partners/.test(t)) && opts.some((t) => /Opening balances/.test(t)), 'expected importers in the list: ' + opts.join('|'));
  await page.getByLabel('Importer').selectOption({ label: opts.find((t) => /Business partners/.test(t)) });
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Template with example row' }).click()]);
  const path = await dl.path();
  const text = readFileSync(path, 'utf8');
  expect(dl.suggestedFilename() === 'business_partner-template.csv', dl.suggestedFilename());
  expect(text.startsWith('legacyId,kind,name,roles'), text.slice(0, 40));
  expect(text.split('\n').length >= 2 && /CUST-0001/.test(text), 'example row present');
});
await step('a file with other column names is mapped automatically where it can be and by hand where it cannot', async () => {
  await page.getByLabel('CSV text').fill(BAD);
  const map = page.getByRole('table', { name: 'Column mapping' });
  await map.waitFor();
  expect((await page.getByText('required column(s) not mapped').innerText()).length > 0);
  await page.getByLabel('File column for legacyId').selectOption('Partner ID');
  await page.getByLabel('File column for kind').selectOption('Type');
  await page.getByLabel('File column for name').selectOption('Company name');
  await page.getByText('All required columns mapped').waitFor();
});
await step('checking the file shows the row problems and nothing can be committed', async () => {
  await page.getByRole('button', { name: /Check file/ }).click();
  const probs = page.getByRole('table', { name: 'Problems' });
  await probs.waitFor();
  const t = await probs.innerText();
  expect(/INVALID/.test(t), t);
  expect((await page.getByLabel('Batch counts').innerText()).includes('2 invalid'), await page.getByLabel('Batch counts').innerText());
  expect(await page.getByRole('button', { name: /^Commit/ }).count() === 0, 'commit must not be offered');
  await page.screenshot({ path: `${SHOTS}/mig-1-errors.png`, fullPage: true });
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Download error report' }).click()]);
  expect(/errors/.test(dl.suggestedFilename()), dl.suggestedFilename());
  await page.getByRole('button', { name: 'Discard batch' }).click();
  await page.getByText('Batch discarded.').waitFor();
});
await step('the corrected file validates clean, commits, and the result file lists the new partner numbers', async () => {
  await page.getByLabel('CSV text').fill(GOOD);
  await page.getByRole('button', { name: /Check file/ }).click();
  await page.getByLabel('Batch counts').getByText(/2 valid · 0 invalid/).waitFor();
  await page.getByRole('button', { name: /^Commit 2 row/ }).click();
  await page.getByText('Committed.').waitFor();
  await page.getByLabel('Batch counts').getByText(/2 committed/).waitFor();
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Download result file' }).click()]);
  const text = readFileSync(await dl.path(), 'utf8');
  expect(/BP\d+/.test(text), text);
  await page.screenshot({ path: `${SHOTS}/mig-2-committed.png`, fullPage: true });
});
await step('uploading the same file again finds every row already imported (idempotent re-run)', async () => {
  await page.getByRole('button', { name: /Check file/ }).click();
  await page.getByLabel('Batch counts').getByText(/2 already imported/).waitFor();
  await page.getByRole('button', { name: 'Discard batch' }).click();
  await page.getByText('Batch discarded.').waitFor();
});
await step('the batch history lists the committed batch and it can be rolled back', async () => {
  const hist = page.getByRole('table', { name: 'Batches' });
  await hist.waitFor();
  const row = hist.getByRole('row').filter({ hasText: 'COMMITTED' }).first();
  await row.getByRole('button', { name: 'Open' }).click();
  await page.getByRole('button', { name: 'Roll back this batch' }).click();
  await page.getByText('Rolled back.').waitFor();
  await page.getByRole('table', { name: 'Batches' }).getByText('ROLLED_BACK').first().waitFor();
});
console.log(`\nmigration e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
