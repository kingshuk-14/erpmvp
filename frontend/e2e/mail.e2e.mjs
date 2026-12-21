// Browser end-to-end check of the Mail delivery log (WP-08): channel off by default, switch it on through configuration, a test message FAILS visibly
// (no mail server is listening), the reason is shown and the row is not "sent", then a fake in-process SMTP server (node, loopback) is started and the
// retry delivers it. Run against the stand-in harness (see backend/standin/README.txt). No external network is used.
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
import net from 'node:net';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n')[0]); fail++; };
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-mail-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
page.setDefaultTimeout(8000);
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
const setting = async (key, value) => { const d = must(await api('/api/config/drafts', 'POST', { key, value, comment: 'e2e' }), 'draft ' + key); must(await api('/api/config/activate', 'POST', { key, version: d.version }), 'activate ' + key); };

// a tiny SMTP server on the loopback interface: accepts one message per connection
const received = [];
function smtp() {
  return new Promise((resolve) => {
    const srv = net.createServer((s) => {
      let data = false, buf = '', from = '', rcpt = [];
      s.write('220 e2e ESMTP\r\n');
      s.on('data', (chunk) => {
        buf += chunk.toString('latin1');
        let i;
        while ((i = buf.indexOf('\r\n')) >= 0) {
          const line = buf.slice(0, i); buf = buf.slice(i + 2);
          if (data) { if (line === '.') { data = false; received.push({ from, rcpt }); s.write('250 2.0.0 Ok: queued as E2EQ1\r\n'); } continue; }
          const u = line.toUpperCase();
          if (u.startsWith('EHLO')) s.write('250 e2e\r\n');
          else if (u.startsWith('MAIL FROM:')) { from = line.slice(10).replace(/[<>]/g, ''); s.write('250 ok\r\n'); }
          else if (u.startsWith('RCPT TO:')) { rcpt.push(line.slice(8).replace(/[<>]/g, '')); s.write('250 ok\r\n'); }
          else if (u === 'DATA') { data = true; s.write('354 go\r\n'); }
          else if (u === 'QUIT') { s.write('221 bye\r\n'); s.end(); }
          else s.write('250 ok\r\n');
        }
      });
    });
    srv.listen(0, '127.0.0.1', () => resolve(srv));
  });
}
const free = await new Promise((r) => { const s = net.createServer().listen(0, '127.0.0.1', () => { const p = s.address().port; s.close(() => r(p)); }); });   // a port nobody listens on
let server;

await step('admin finds the Mail delivery log and sees that the channel is switched off by default', async () => {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill('admin');
  await page.getByLabel('Password').fill(ADMIN_PW);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByRole('link', { name: /Admin Console/ }).click();
  await page.getByRole('link', { name: 'Mail delivery log' }).click();
  await page.getByRole('heading', { name: 'Mail delivery log' }).waitFor();
  await page.getByText('E-mail channel switched off').waitFor();
  expect(await page.getByText('No messages yet.').count() === 1, 'empty log');
  expect(await page.getByRole('button', { name: 'Send test message' }).count() === 0, 'no test send while off');
  const r = await api('/api/mail/test', 'POST', { docType: 'ALERT', to: 'a@example.com' });
  expect(r.status === 409, 'test send refused while off: ' + r.status);
});
await step('configure the channel (nothing listens on the port) and see the configuration problems listed', async () => {
  for (const [k, v] of [['mail.enabled', true], ['mail.smtp.host', '127.0.0.1'], ['mail.smtp.port', free], ['mail.smtp.tls_mode', 'NONE'], ['mail.sender.alert', 'AlphaVyne Alerts <alerts@example.com>'], ['mail.reply_to.alert', 'ops@example.com']]) await setting(k, v);
  await page.reload();
  await page.getByTestId('mail-status').waitFor();
  const t = await page.getByTestId('mail-status').innerText();
  expect(/On, transport SMTP/.test(t), t);
  const problems = await page.getByTestId('mail-problems').innerText();
  expect(/mail\.internal_domains/.test(problems) && /PURCHASE_ORDER/.test(problems) && /placeholder/i.test(problems), problems);
});
await step('a test message fails visibly, says the document would NOT be marked sent, and offers Retry', async () => {
  await page.getByLabel('To', { exact: true }).fill('ops@example.com');
  await page.getByRole('button', { name: 'Send test message' }).click();
  await page.getByTestId('mail-note').waitFor();
  expect(/FAILED/.test(await page.getByTestId('mail-note').innerText()), 'note');
  const row = page.getByRole('row', { name: /AlphaVyne mail test/ });
  await row.waitFor();
  const text = await row.innerText();
  expect(/FAILED/.test(text) && /NOT marked as sent/.test(text), text);
  await page.getByRole('button', { name: /Retry delivery/ }).waitFor();
  expect(received.length === 0, 'nothing sent');
});
await step('after the mail server comes up, Retry delivers the same row and records the provider id', async () => {
  server = await smtp();
  await setting('mail.smtp.port', server.address().port);
  await page.getByRole('button', { name: /Retry delivery/ }).click();
  await page.getByText(/Retried\. Delivery \d+: SENT/).waitFor();
  const row = page.getByRole('row', { name: /AlphaVyne mail test/ });
  await row.getByText('SENT', { exact: true }).waitFor();
  const text = await row.innerText();
  expect(/E2EQ1/.test(text), text);
  expect(await page.getByRole('button', { name: /Retry delivery/ }).count() === 0, 'a sent message cannot be retried');
  expect(received.length === 1 && received[0].from === 'alerts@example.com' && received[0].rcpt[0] === 'ops@example.com', JSON.stringify(received));
  const list = must(await api('/api/mail/deliveries'), 'list');
  expect(list.length === 1 && list[0].attempts === 2 && list[0].status === 'SENT', JSON.stringify(list));
  expect(!JSON.stringify(list).includes('body') || list[0].bodyRetained === true, 'the API never returns the text');
});
await step('a policy refusal (kind without a sender identity) is SUPPRESSED, explained and not retryable', async () => {
  await page.getByLabel('Kind', { exact: true }).selectOption('OFFER');
  await page.getByLabel('To', { exact: true }).fill('cand@example.com');
  await page.getByRole('button', { name: 'Send test message' }).click();
  await page.getByText(/Test message\. Delivery \d+: SUPPRESSED/).waitFor();
  const row = page.getByRole('row', { name: /SUPPRESSED/ }).first();
  const text = await row.innerText();
  expect(/mail\.sender\.offer/.test(text) && /NOT marked as sent/.test(text), text);
  expect(received.length === 1, 'nothing more was sent');
  await page.getByLabel('Outcome filter').selectOption('SENT');
  await page.getByRole('row', { name: /AlphaVyne mail test/ }).waitFor();
  expect(await page.getByRole('row', { name: /SUPPRESSED/ }).count() === 0, 'filter');
});

await browser.close();
server?.close();
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
