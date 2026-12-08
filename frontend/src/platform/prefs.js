// Per-browser UI preferences: theme (system|light|dark), density (cozy|compact), side-navigation collapsed state, recent items.
// Stored in localStorage under alphavyne.ui.*; every access is guarded (storage can be blocked). Nothing leaves the browser.
import { useSyncExternalStore } from 'react';

const KEY = 'alphavyne.ui.';
const mem = {};
const subs = new Set();
const get = (k, d) => { try { return localStorage.getItem(KEY + k) ?? mem[k] ?? d; } catch { return mem[k] ?? d; } };
const set = (k, v) => { mem[k] = v; try { localStorage.setItem(KEY + k, v); } catch { /* memory only */ } subs.forEach((f) => f()); };
const subscribe = (f) => { subs.add(f); return () => subs.delete(f); };

export const THEMES = ['system', 'light', 'dark'];
export const DENSITIES = ['cozy', 'compact'];
const oneOf = (v, list, d) => (list.includes(v) ? v : d);

export const getTheme = () => oneOf(get('theme', 'system'), THEMES, 'system');
export const getDensity = () => oneOf(get('density', 'cozy'), DENSITIES, 'cozy');
export const getNavCollapsed = () => get('navCollapsed', '0') === '1';

/** Applies theme and density to <html>. 'system' removes the attribute so the OS preference decides. */
export function applyPrefs(root = document.documentElement) {
  const t = getTheme();
  if (t === 'system') root.removeAttribute('data-theme'); else root.setAttribute('data-theme', t);
  root.setAttribute('data-density', getDensity());
}
export const setTheme = (t) => { set('theme', oneOf(t, THEMES, 'system')); applyPrefs(); };
export const setDensity = (d) => { set('density', oneOf(d, DENSITIES, 'cozy')); applyPrefs(); };
export const setNavCollapsed = (c) => set('navCollapsed', c ? '1' : '0');

export const useTheme = () => useSyncExternalStore(subscribe, getTheme);
export const useDensity = () => useSyncExternalStore(subscribe, getDensity);
export const useNavCollapsed = () => useSyncExternalStore(subscribe, getNavCollapsed);

// Recent items for the launchpad and the command palette: [{ path, title, at }], newest first, at most 12, never sent anywhere.
export const recentList = () => { try { const v = JSON.parse(get('recent', '[]')); return Array.isArray(v) ? v : []; } catch { return []; } };
export function pushRecent(path, title, sub = '') {
  if (!path || !title || path === '/' || path.startsWith('/login')) return;
  const next = [{ path, title, sub, at: Date.now() }, ...recentList().filter((r) => r.path !== path)].slice(0, 12);
  set('recent', JSON.stringify(next));
}
export const useRecent = () => { useSyncExternalStore(subscribe, () => get('recent', '[]')); return recentList(); };
