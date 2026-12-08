// OIDC authorization code flow with PKCE (RFC 7636) for the single-page app. No client secret, no implicit flow, no third-party library.
// The API accepts the IdP's ACCESS token as the bearer token (resource-server mode); there is no refresh token in a browser, so when the
// token expires the user signs in again. State and PKCE verifier live in sessionStorage for the duration of the redirect only.
// WP-12 (A-61, A-242): the app never asks for or keeps a refresh token (offline_access is stripped from the scope, a refresh_token in the token response is
// dropped on the floor), and when the server lists acr values the authorization request carries them (acr_values) so the IdP performs a STEP-UP for this
// sign-in; the API then accepts only a token whose "acr" is one of them. The session token lives in sessionStorage (see session.js), never in localStorage.
const KEY = 'alphavyne.oidc.pending';
const b64url = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

export const randomString = (bytes = 32) => b64url(crypto.getRandomValues(new Uint8Array(bytes)));
export async function pkceChallenge(verifier) {
  return b64url(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier)));
}

// The app uses hash routing, and an OAuth redirect URI may not contain a fragment, so the IdP returns to the site root ("<origin>/") with ?code=&state=;
// App.jsx shows the callback screen when isOidcReturn() is true.
export const callbackUri = (origin = window.location.origin) => `${origin}/`;

/** True when the page was opened by an IdP redirect that we started (query has state and code/error, and a pending request exists). */
export function isOidcReturn(search = window.location.search, storage = sessionStorage) {
  const p = new URLSearchParams(search);
  let pending = null;
  try { pending = storage.getItem(KEY); } catch { /* none */ }
  return !!pending && !!p.get('state') && (!!p.get('code') || !!p.get('error'));
}

let discovered = null;
/** The IdP's endpoints from its discovery document (the IdP must allow this origin by CORS; Keycloak does for its client's web origins). */
export async function discover(issuer, fetchFn = fetch) {
  if (discovered?.issuer === issuer) return discovered;
  const r = await fetchFn(`${issuer.replace(/\/+$/, '')}/.well-known/openid-configuration`);
  if (!r.ok) throw new Error('The identity provider could not be reached.');
  const d = await r.json();
  if (d.issuer !== issuer.replace(/\/+$/, '') && d.issuer !== issuer) throw new Error('The identity provider reported a different issuer.');
  if (!d.authorization_endpoint || !d.token_endpoint) throw new Error('The identity provider configuration is incomplete.');
  discovered = d;
  return d;
}

/** Removes offline_access (a refresh token request) whatever the server-side configuration says. */
export const safeScope = (scope) => String(scope || 'openid profile').split(/\s+/).filter((s) => s && s !== 'offline_access').join(' ') || 'openid';

export function buildAuthorizeUrl({ authorizationEndpoint, clientId, redirectUri, scope, state, challenge, acrValues }) {
  const q = new URLSearchParams({ response_type: 'code', client_id: clientId, redirect_uri: redirectUri, scope: safeScope(scope), state, code_challenge: challenge, code_challenge_method: 'S256' });
  if (acrValues && String(acrValues).trim()) q.set('acr_values', String(acrValues).trim());
  return `${authorizationEndpoint}${authorizationEndpoint.includes('?') ? '&' : '?'}${q}`;
}

/** Sends the browser to the IdP. `mode` is the /api/auth/mode payload; `from` is where to return afterwards. */
export async function startLogin(mode, from = '/', { fetchFn = fetch, assign = (u) => window.location.assign(u), storage = sessionStorage } = {}) {
  const d = await discover(mode.issuer, fetchFn);
  const verifier = randomString(48), state = randomString(24);
  storage.setItem(KEY, JSON.stringify({ verifier, state, from, issuer: mode.issuer, clientId: mode.clientId }));
  assign(buildAuthorizeUrl({ authorizationEndpoint: d.authorization_endpoint, clientId: mode.clientId, redirectUri: callbackUri(), scope: mode.scope || 'openid profile', state, challenge: await pkceChallenge(verifier), acrValues: mode.acrValues }));
}

/** Handles the return from the IdP (?code=&state=) : checks state, exchanges the code (with the verifier) and returns { token, expiresAt, from }. */
export async function completeLogin(search, { fetchFn = fetch, storage = sessionStorage, now = () => Date.now() } = {}) {
  const p = new URLSearchParams(search);
  let pending = null;
  try { pending = JSON.parse(storage.getItem(KEY)); } catch { /* none */ }
  storage.removeItem(KEY);                                   // single use
  if (p.get('error')) throw new Error(`Sign-in was refused by the identity provider (${p.get('error')}).`);
  if (!pending || !p.get('state') || p.get('state') !== pending.state) throw new Error('The sign-in response did not match the request. Start again.');
  if (!p.get('code')) throw new Error('The identity provider returned no authorization code.');
  const d = await discover(pending.issuer, fetchFn);
  const r = await fetchFn(d.token_endpoint, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'authorization_code', code: p.get('code'), redirect_uri: callbackUri(), client_id: pending.clientId, code_verifier: pending.verifier }),
  });
  const t = await r.json().catch(() => ({}));
  if (!r.ok || !t.access_token) throw new Error('The identity provider did not accept the sign-in code. Start again.');
  // t.refresh_token and t.id_token are deliberately NOT returned or stored.
  return { token: t.access_token, expiresAt: Math.floor(now() / 1000) + Number(t.expires_in ?? 300), from: pending.from || '/' };
}
