import { useEffect } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import { http } from '../api.js';
import { useAuth } from './Auth.jsx';
import { setTheme, setDensity } from './prefs.js';
import { loadLanguage } from './i18n.js';
import { landingTarget } from './prefsLogic.js';

/** Applies the account's saved preferences once per sign-in: theme, density, language (translations) and landing page. Nothing here blocks the app if the call fails. */
export default function AccountPrefs() {
  const { me } = useAuth();
  const nav = useNavigate();
  const loc = useLocation();
  const user = me?.username;
  useEffect(() => {
    if (!user) { loadLanguage('en'); return undefined; }
    let live = true;
    http('GET', '/api/me/settings/preferences').then((p) => {
      if (!live || !p) return;
      if (p.theme) setTheme(p.theme);
      if (p.density) setDensity(p.density);
      loadLanguage(p.language);
      const to = landingTarget(p, loc.pathname);
      if (to) nav(to, { replace: true });
    }).catch(() => {});
    return () => { live = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [user]);
  return null;
}
