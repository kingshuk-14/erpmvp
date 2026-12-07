import { describe, it, expect, vi, afterEach, beforeEach } from 'vitest';
import { can, canAny, getToken, setSession, clearSession, getSession } from '../../session.js';
import { http, ApiError } from '../../api.js';
import { effective, groupPermissions, isDirty, parseList, toggle, toList } from '../../admin/matrix.js';

const me = { permissions: ['fi.account.read', 'admin.console.access'] };

describe('permission gating helpers', () => {
  it('checks exact permission codes only', () => {
    expect(can(me, 'fi.account.read')).toBe(true);
    expect(can(me, 'fi.account')).toBe(false);
    expect(can(me, 'fi.journal.post')).toBe(false);
    expect(can(null, 'fi.account.read')).toBe(false);
    expect(can({}, 'x.y.z')).toBe(false);
    expect(canAny(me, ['a.b.c', 'admin.console.access'])).toBe(true);
    expect(canAny(me, [])).toBe(false);
  });
});

describe('session', () => {
  beforeEach(() => clearSession());
  it('keeps and clears the token (memory fallback when sessionStorage is unavailable)', () => {
    expect(getToken()).toBeNull();
    setSession({ token: 't1', expiresAt: Math.floor(Date.now() / 1000) + 600, user: me });
    expect(getToken()).toBe('t1');
    clearSession();
    expect(getToken()).toBeNull();
  });
  it('drops an expired token', () => {
    setSession({ token: 't2', expiresAt: Math.floor(Date.now() / 1000) - 5, user: me });
    expect(getSession()).toBeNull();
  });
});

describe('http client', () => {
  afterEach(() => { vi.unstubAllGlobals(); clearSession(); });
  const ok = (body, status = 200) => ({ ok: status < 400, status, json: async () => body });

  it('sends the bearer token and JSON body', async () => {
    setSession({ token: 'abc', expiresAt: Math.floor(Date.now() / 1000) + 600, user: me });
    const f = vi.fn(async () => ok({ a: 1 }));
    vi.stubGlobal('fetch', f);
    await http('POST', '/api/x', { k: 1 });
    const [url, init] = f.mock.calls[0];
    expect(url).toBe('/api/x');
    expect(init.headers.Authorization).toBe('Bearer abc');
    expect(init.headers['Content-Type']).toBe('application/json');
    expect(init.body).toBe('{"k":1}');
  });
  it('sends no Authorization header when signed out', async () => {
    const f = vi.fn(async () => ok({}));
    vi.stubGlobal('fetch', f);
    await http('GET', '/api/auth/mode');
    expect(f.mock.calls[0][1].headers.Authorization).toBeUndefined();
  });
  it('a 401 while signed in ends the session; a 403 does not', async () => {
    setSession({ token: 'abc', expiresAt: Math.floor(Date.now() / 1000) + 600, user: me });
    vi.stubGlobal('fetch', vi.fn(async () => ok({ errors: ['Forbidden'] }, 403)));
    const e403 = await http('GET', '/api/x').catch((e) => e);
    expect(e403).toBeInstanceOf(ApiError);
    expect(e403.status).toBe(403);
    expect(getToken()).toBe('abc');
    vi.stubGlobal('fetch', vi.fn(async () => ok({ errors: ['Unauthorized'] }, 401)));
    await http('GET', '/api/x').catch(() => {});
    expect(getToken()).toBeNull();
  });
});

describe('permission matrix logic', () => {
  const role = { code: 'R', permissions: ['a.b.read', 'a.b.update'] };
  it('groups by module and sorts', () => {
    const g = groupPermissions([{ code: 'z.o.read', module: 'z' }, { code: 'a.o.update', module: 'a' }, { code: 'a.o.read', module: 'a' }]);
    expect(g.map((x) => x.module)).toEqual(['a', 'z']);
    expect(g[0].items.map((x) => x.code)).toEqual(['a.o.read', 'a.o.update']);
  });
  it('toggling tracks unsaved edits and returns to clean when flipped back', () => {
    let e = {};
    e = toggle(role, e, 'a.b.read');           // remove saved permission
    expect(effective(role, e).has('a.b.read')).toBe(false);
    expect(isDirty(e)).toBe(true);
    e = toggle(role, e, 'c.d.create');         // add new
    expect(toList(role, e)).toEqual(['a.b.update', 'c.d.create']);
    e = toggle(role, e, 'a.b.read');           // flip back
    e = toggle(role, e, 'c.d.create');
    expect(isDirty(e)).toBe(false);
    expect(toList(role, e)).toEqual(['a.b.read', 'a.b.update']);
  });
  it('parses scope lists', () => {
    expect(parseList(' 1000, 2000 ,1000,,')).toEqual(['1000', '2000']);
    expect(parseList('*')).toEqual(['*']);
    expect(parseList('')).toEqual([]);
  });
});
