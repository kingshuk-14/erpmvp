// Browser e2e for the AI settings screen (A-10): default-deny, provider setup, enable, routing, redaction before send, usage log.
// The "provider" is a LOCAL fake OpenAI-compatible server started by this script; no real endpoint is ever called.
import { createRequire } from 'node:module';
import { createServer } from 'node:http';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });
let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0,6).join(' / ')); fail++; };
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

const seen = [];
const fake = createServer((req, res) => {
  let b = ''; req.on('data', (d) => (b += d)); req.on('end', () => {
    seen.push({ url: req.url, body: b });
    res.setHeader('Content-Type', 'application/json');
    res.end(JSON.stringify({ choices: [{ message: { content: 'Answer from the fake provider.' } }], usage: { prompt_tokens: 12, completion_tokens: 4 } }));
  });
});
await new Promise((r) => fake.listen(0, '127.0.0.1', r));
const FAKE = `http://127.0.0.1:${fake.address().port}/v1`;

const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
page.setDefaultTimeout(8000);
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 4\d\d/.test(m.text())) consoleErrors.push(m.text()); });
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-ai-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const openPanel = async () => { if (!(await page.getByLabel('Message').isVisible())) await page.getByRole('button', { name: 'AI assistant' }).click(); await page.getByLabel('Message').waitFor(); };
const ask = async (msg) => {
  await page.getByLabel('Message').fill(msg);
  await page.getByRole('button', { name: 'Ask', exact: true }).click();
};

await page.goto(BASE + '/#/login');
await page.getByLabel('Username').fill('admin');
await page.getByLabel('Password').fill(ADMIN_PW);
await page.getByRole('button', { name: 'Sign in' }).click();
await page.getByTestId('whoami').waitFor();

await step('default-deny: no provider, banner says nothing leaves, usage log empty', async () => {
  await page.goto(BASE + '/#/admin/ai');
  await page.getByText('No external AI provider is enabled').waitFor();
  await page.getByText('No provider configured.').waitFor();
  await page.getByText('No external AI call has been made.').waitFor();
});
await step('a pasted API key is refused: credentials are env references only', async () => {
  await page.getByLabel('Provider id').fill('local-llm');
  await page.getByLabel('Endpoint').fill(FAKE);
  await page.getByLabel('Model').fill('llama-test');
  await page.getByLabel('Credential reference').fill('sk-live-1234567890');
  await page.getByLabel('BUSINESS_DATA').check();
  await page.getByRole('button', { name: 'Save provider' }).click();
  await page.getByText('never entered here').waitFor();
});
await step('provider is saved disabled; routing to it still sends nothing', async () => {
  await page.getByLabel('Credential reference').fill('');
  await page.getByRole('button', { name: 'Save provider' }).click();
  await page.getByText('stays switched off').waitFor();
  const row = page.locator('table[aria-label="AI providers"] tr', { hasText: 'local-llm' });
  await row.getByText('disabled', { exact: true }).waitFor();
  await page.getByLabel('Route copilot').selectOption('local-llm');
  await page.getByText('Route saved.').waitFor();
  await openPanel();
  await ask('hello assistant');
  await page.waitForTimeout(800);
  expect(seen.length === 0, 'nothing may be sent while the provider is disabled');
  await page.getByRole('button', { name: 'Close assistant' }).click();
});
await step('enabling sends traffic; email and IBAN are redacted before send; the usage log shows the call', async () => {
  await page.goto(BASE + '/#/admin/ai');
  await page.getByRole('button', { name: 'Enable local-llm' }).click();
  await page.getByText('Provider enabled.').waitFor();
  await openPanel();
  await ask('mail jane.roe@example.com iban DE89370400440532013000 please');
  await page.locator('.ai-msg.assistant').filter({ hasText: 'Answer from the fake provider.' }).waitFor();
  expect(seen.length === 1, 'one request reached the fake provider');
  expect(!seen[0].body.includes('jane.roe@example.com') && !seen[0].body.includes('DE89370400440532013000'), 'redacted before send');
  expect(seen[0].body.includes('[EMAIL]') && seen[0].body.includes('[IBAN]'), 'placeholders present');
  await page.getByRole('button', { name: 'Close assistant' }).click();
  await page.goto(BASE + '/#/admin/ai');
  await page.getByRole('button', { name: 'Refresh usage log' }).click();
  const log = page.locator('table[aria-label="AI usage log"]');
  await log.getByText('OK', { exact: true }).waitFor();
  expect((await log.innerText()).includes('12/4'), 'tokens logged');
});
await step('disabling stops traffic again; redaction rules can be saved and are flagged customised', async () => {
  await page.getByRole('button', { name: 'Disable local-llm' }).click();
  await page.getByText('Provider disabled.').waitFor();
  await page.getByRole('button', { name: 'Enable local-llm' }).waitFor();
  await page.getByLabel('Rule email enabled').uncheck();
  await page.getByRole('button', { name: 'Save redaction rules' }).click();
  await page.getByText('Redaction rules saved.').waitFor();
  await page.getByText('customised').waitFor();
  await openPanel();
  await ask('again');
  await page.waitForTimeout(800);
  expect(seen.length === 1, 'no further request after disabling');
});
await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
await browser.close(); fake.close();
console.log(`\nai: passed=${pass} failed=${fail}`);
process.exit(fail ? 1 : 0);
