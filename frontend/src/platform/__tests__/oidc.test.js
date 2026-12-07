import { describe, it, expect } from 'vitest';
import { buildAuthorizeUrl, completeLogin, pkceChallenge, startLogin } from '../oidc.js';

const mem = () => { const m = new Map(); return { getItem: (k) => m.get(k) ?? null, setItem: (k, v) => m.set(k, v), removeItem: (k) => m.delete(k), m }; };
globalThis.window = globalThis.window ?? { location: { origin: 'https://erp.example.com' } };
const mode = { mode: 'oidc', issuer: 'https://idp.example.com/realms/avb', clientId: 'alphavyne-web', scope: 'openid profile' };
const disco = { issuer: mode.issuer, authorization_endpoint: 'https://idp.example.com/auth', token_endpoint: 'https://idp.example.com/token' };

describe('PKCE', () => {
  it('matches the RFC 7636 appendix B test vector', async () => {
    expect(await pkceChallenge('dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk')).toBe('E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM');
  });
  it('builds an authorize URL with code + S256', () => {
    const u = new URL(buildAuthorizeUrl({ authorizationEndpoint: disco.authorization_endpoint, clientId: 'c', redirectUri: 'https://a/b', scope: 'openid', state: 's', challenge: 'ch' }));
    expect(u.searchParams.get('response_type')).toBe('code');
    expect(u.searchParams.get('code_challenge_method')).toBe('S256');
    expect(u.searchParams.get('code_challenge')).toBe('ch');
    expect(u.searchParams.get('redirect_uri')).toBe('https://a/b');
  });
});

describe('authorization code flow', () => {
  const fetchFn = (calls) => async (url, init) => {
    calls.push({ url, init });
    if (String(url).endsWith('/.well-known/openid-configuration')) return { ok: true, json: async () => disco };
    return { ok: true, json: async () => ({ access_token: 'at-1', expires_in: 600 }) };
  };
  it('redirects with a challenge, then exchanges the code with the matching verifier, once', async () => {
    const storage = mem(), calls = []; let go = null;
    await startLogin(mode, '/finance', { fetchFn: fetchFn(calls), assign: (u) => { go = new URL(u); }, storage });
    const state = go.searchParams.get('state'), challenge = go.searchParams.get('code_challenge');
    const r = await completeLogin(`?code=abc&state=${state}`, { fetchFn: fetchFn(calls), storage, now: () => 1_000_000 });
    expect(r).toEqual({ token: 'at-1', expiresAt: 1000 + 600, from: '/finance' });
    const body = calls.at(-1).init.body;
    expect(body.get('grant_type')).toBe('authorization_code');
    expect(body.get('code')).toBe('abc');
    expect(await pkceChallenge(body.get('code_verifier'))).toBe(challenge);
    await expect(completeLogin(`?code=abc&state=${state}`, { fetchFn: fetchFn(calls), storage })).rejects.toThrow(/did not match/);
  });
  it('rejects a wrong state, an IdP error and a refused code', async () => {
    const storage = mem(), calls = []; let go = null;
    await startLogin(mode, '/', { fetchFn: fetchFn(calls), assign: (u) => { go = new URL(u); }, storage });
    await expect(completeLogin('?code=abc&state=forged', { fetchFn: fetchFn(calls), storage })).rejects.toThrow(/did not match/);
    await startLogin(mode, '/', { fetchFn: fetchFn(calls), assign: (u) => { go = new URL(u); }, storage });
    await expect(completeLogin('?error=access_denied', { fetchFn: fetchFn(calls), storage })).rejects.toThrow(/refused/);
    await startLogin(mode, '/', { fetchFn: fetchFn(calls), assign: (u) => { go = new URL(u); }, storage });
    const bad = async (url) => String(url).endsWith('openid-configuration') ? { ok: true, json: async () => disco } : { ok: false, json: async () => ({}) };
    await expect(completeLogin(`?code=x&state=${go.searchParams.get('state')}`, { fetchFn: bad, storage })).rejects.toThrow(/did not accept/);
  });
});
