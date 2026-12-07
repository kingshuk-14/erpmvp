// OIDC sign-in (authorization code + PKCE) against a FAKE identity provider implemented with Playwright route interception.
// Proves the SPA's redirect, state and PKCE handling, the token exchange request and that the API call after sign-in carries the IdP's access token.
// Does NOT prove anything about a real IdP (Keycloak etc.) or about the back end validating a real OIDC token.
import { createRequire } from 'node:module';
import { createHash } from 'node:crypto';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const IDP = 'https://idp.test/realms/avb';
let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n')[0]); fail++; };
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1200, height: 800 } })).newPage();
const cors = { 'access-control-allow-origin': '*', 'access-control-allow-headers': '*' };
const seen = { authorize: null, token: null, meAuth: null, tokenCalls: 0 };
await page.route('**/api/auth/mode', (r) => r.fulfill({ json: { mode: 'oidc', issuer: IDP, clientId: 'alphavyne-web', scope: 'openid profile' } }));
await page.route(`${IDP}/.well-known/openid-configuration`, (r) => r.fulfill({ headers: cors, json: { issuer: IDP, authorization_endpoint: `${IDP}/auth`, token_endpoint: `${IDP}/token` } }));
await page.route(`${IDP}/auth**`, (r) => {
  const u = new URL(r.request().url());
  seen.authorize = Object.fromEntries(u.searchParams);
  r.fulfill({ status: 302, headers: { location: `${BASE}/?code=CODE-1&state=${encodeURIComponent(u.searchParams.get('state'))}` } });
});
await page.route(`${IDP}/token`, (r) => {
  seen.tokenCalls++;
  seen.token = Object.fromEntries(new URLSearchParams(r.request().postData() ?? ''));
  r.fulfill({ headers: cors, json: { access_token: 'fake-access-token', expires_in: 600, token_type: 'Bearer' } });
});
await page.route('**/api/auth/me', (r) => {
  seen.meAuth = r.request().headers().authorization;
  r.fulfill({ json: { username: 'sso.user', displayName: 'SSO User', permissions: [], scopes: {} } });
});
await page.route(/\/api\/(?!auth\/)/, (r) => r.fulfill({ json: [] }));

await step('login page offers single sign-on next to the local form', async () => {
  await page.goto(`${BASE}/login`);
  await page.getByTestId('sso-login').waitFor();
  expect(await page.getByLabel('Username').isVisible(), 'local username field still shown');
});
await step('single sign-on redirects with code + S256 challenge and a state', async () => {
  await page.getByTestId('sso-login').click();
  await page.waitForFunction(() => !!sessionStorage.getItem('alphavyne.session'), null, { timeout: 15000 });
  expect(seen.authorize, 'the IdP authorize endpoint was called');
  expect(seen.authorize.response_type === 'code' && seen.authorize.code_challenge_method === 'S256', 'code flow with S256');
  expect(seen.authorize.client_id === 'alphavyne-web', 'public client id');
  expect(seen.authorize.redirect_uri === `${BASE}/`, 'redirect uri');
  expect(seen.authorize.state && seen.authorize.state.length >= 16, 'state present');
});
await step('the code is exchanged with the verifier that matches the challenge', async () => {
  expect(seen.token, 'token endpoint called');
  expect(seen.token.grant_type === 'authorization_code' && seen.token.code === 'CODE-1', 'grant and code');
  const challenge = createHash('sha256').update(seen.token.code_verifier).digest('base64url');
  expect(challenge === seen.authorize.code_challenge, 'verifier hashes to the challenge');
  expect(!('client_secret' in seen.token), 'no client secret from a browser');
});
await step('the API is called with the IdP access token and a session starts', async () => {
  expect(seen.meAuth === 'Bearer fake-access-token', 'me called with the bearer token: ' + seen.meAuth);
  const s = await page.evaluate(() => JSON.parse(sessionStorage.getItem('alphavyne.session') ?? 'null'));
  expect(s?.token === 'fake-access-token' && s.user?.username === 'sso.user', 'session stored');
  expect(await page.evaluate(() => sessionStorage.getItem('alphavyne.oidc.pending')) === null, 'pending PKCE state removed');
});
await step('a callback with a forged state is refused and no token is requested', async () => {
  await page.evaluate(() => { sessionStorage.clear(); sessionStorage.setItem('alphavyne.oidc.pending', JSON.stringify({ verifier: 'v', state: 'real', from: '/', issuer: 'https://idp.test/realms/avb', clientId: 'alphavyne-web' })); });
  const before = seen.tokenCalls;
  await page.goto(`${BASE}/?code=evil&state=forged`);
  await page.getByText('Single sign-on failed').waitFor();
  expect(await page.getByText(/did not match/).isVisible(), 'explains the mismatch');
  expect(seen.tokenCalls === before, 'token endpoint untouched');
});
await step('an IdP error response is shown and returns to sign-in', async () => {
  await page.evaluate(() => sessionStorage.setItem('alphavyne.oidc.pending', JSON.stringify({ verifier: 'v', state: 'real', from: '/', issuer: 'https://idp.test/realms/avb', clientId: 'alphavyne-web' })));
  await page.goto(`${BASE}/?error=access_denied&state=real`);
  await page.getByText(/refused by the identity provider/).waitFor();
  await page.getByRole('button', { name: 'Back to sign in' }).click();
  await page.waitForURL('**/#/login');
});
await browser.close();
console.log(`oidc e2e: passed=${pass} failed=${fail}`);
process.exit(fail ? 1 : 0);
