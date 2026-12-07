// Session token + permission helpers. The token lives in sessionStorage (cleared when the tab closes); every access is
// guarded because storage can be unavailable (private mode, blocked site data).
const KEY = 'alphavyne.session';
let mem = null;
const listeners = new Set();

const read = () => { try { return JSON.parse(sessionStorage.getItem(KEY)); } catch { return mem; } };
const write = (v) => { mem = v; try { if (v) sessionStorage.setItem(KEY, JSON.stringify(v)); else sessionStorage.removeItem(KEY); } catch { /* memory only */ } };

export function getSession() {
  const s = read() ?? mem;
  if (s && s.expiresAt && s.expiresAt * 1000 < Date.now()) { write(null); return null; }
  return s ?? null;
}
export const getToken = () => getSession()?.token ?? null;
export function setSession(s) { write(s); listeners.forEach((f) => f()); }
export function clearSession() { write(null); listeners.forEach((f) => f()); }
export const onSessionChange = (f) => { listeners.add(f); return () => listeners.delete(f); };

/** True when the signed-in user (the /api/auth/me payload) holds the permission. The server stays authoritative. */
export const can = (me, code) => !!me && Array.isArray(me.permissions) && me.permissions.includes(code);
export const canAny = (me, codes) => codes.some((c) => can(me, c));
