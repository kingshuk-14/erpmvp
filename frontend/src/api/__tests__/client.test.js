import { describe, it, expect, vi, afterEach } from 'vitest';
import { operations, aiAdminEnabled, wmBinStock } from '../generated/client.js';
import { setSession, clearSession } from '../../session.js';

afterEach(() => { vi.unstubAllGlobals(); clearSession(); });
const reply = (body, status = 200) => ({ ok: status < 300, status, json: async () => body, text: async () => JSON.stringify(body) });

describe('generated API client', () => {
  it('covers the API surface and every operation names its permission', () => {
    const all = Object.values(operations);
    expect(all.length).toBeGreaterThan(300);
    expect(all.every((o) => o.permission)).toBe(true);
    expect(all.filter((o) => o.permission === 'PUBLIC').map((o) => o.path).sort()).toContain('/api/auth/login');
  });
  it('sends path parameters encoded, query strings without empties, the body and the bearer token', async () => {
    setSession({ token: 'tok', expiresAt: Math.floor(Date.now() / 1000) + 600, user: {} });
    const f = vi.fn(async () => reply({ ok: true }));
    vi.stubGlobal('fetch', f);
    await aiAdminEnabled({ id: 'a/b c', body: { enabled: true } });
    expect(f.mock.calls[0][0]).toBe('/api/ai/settings/providers/a%2Fb%20c/enabled');
    expect(f.mock.calls[0][1].method).toBe('POST');
    expect(f.mock.calls[0][1].body).toBe('{"enabled":true}');
    expect(f.mock.calls[0][1].headers.Authorization).toBe('Bearer tok');
    await wmBinStock({ query: { plant: '1010', material: '', storageLocation: undefined } });
    expect(f.mock.calls[1][0]).toBe('/api/wm/bin-stock?plant=1010');
    await wmBinStock();
    expect(f.mock.calls[2][0]).toBe('/api/wm/bin-stock');
  });
});
