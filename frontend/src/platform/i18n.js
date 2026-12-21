// UI and master-data translations (PLATFORM-083/084). Texts come from reference data; a missing text always falls back to the screen's own, so nothing breaks.
import { useSyncExternalStore } from 'react';
import { http } from '../api.js';

let bundle = { language: 'en', ui: {}, master: {} };
const subs = new Set();
const subscribe = (f) => { subs.add(f); return () => subs.delete(f); };

/** Pure lookup: text for a key, else the fallback, else the key. */
export const lookup = (b, key, fallback) => (b?.ui && Object.prototype.hasOwnProperty.call(b.ui, key) ? b.ui[key] : (fallback ?? key));
/** Pure lookup of a master-data text (kind + record code), else the record's own name. */
export const masterLookup = (b, kind, code, fallback) => { const v = b?.master?.[`${kind}|${code}`]; return v ?? fallback ?? code; };

export const t = (key, fallback) => lookup(bundle, key, fallback);
export const tMaster = (kind, code, fallback) => masterLookup(bundle, kind, code, fallback);
export const useBundle = () => useSyncExternalStore(subscribe, () => bundle);

export function setBundle(b) {
  bundle = b && b.ui ? b : { language: 'en', ui: {}, master: {} };
  if (typeof document !== 'undefined') document.documentElement.setAttribute('lang', bundle.language || 'en');
  subs.forEach((f) => f());
}
/** Loads the bundle for a language; English (the screens' own text) and any failure leave the screens as they are. */
export async function loadLanguage(language) {
  if (!language || language === 'en') { setBundle(null); return; }
  try { setBundle(await http('GET', `/api/me/translations/${encodeURIComponent(language)}`)); } catch { setBundle(null); }
}
export const availableLanguages = async () => { try { const l = await http('GET', '/api/me/translations'); return Array.isArray(l) && l.length ? l : ['en']; } catch { return ['en']; } };
