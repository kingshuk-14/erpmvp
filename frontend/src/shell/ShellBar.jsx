import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import Icon from '../components/Icon.jsx';
import { Popover } from '../components/Overlays.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { useAiPanel } from '../platform/AiPanel.jsx';
import { platform } from '../platform/platformApi.js';
import { useQuery } from '../api.js';
import { notify, workflow } from '../docs/docApi.js';
import { POLL_MS, arrivalMessage, arrivals, unreadBadge } from '../platform/notifyLogic.js';
import { useToast } from '../components/Toast.jsx';
import { DENSITIES, THEMES, setDensity, setTheme, useDensity, useRecent, useTheme } from '../platform/prefs.js';
import { ADMIN_SECTIONS } from '../admin/sections.js';
import { DASHBOARDS, canSeeDashboard } from '../dashboards/registry.js';
import { moduleIcon } from './navIcons.js';
import CommandPalette from './CommandPalette.jsx';

const THEME_LABEL = { system: 'System', light: 'Light', dark: 'Dark' };
const THEME_ICON = { system: 'monitor', light: 'sun', dark: 'moon' };
const initials = (name = '') => name.split(/\s+/).filter(Boolean).slice(0, 2).map((p) => p[0]).join('').toUpperCase() || '?';

/**
 * Top shell bar (Fiori "shell bar"): menu toggle, brand, module title, global search / command palette (Ctrl+K), "All modules", approvals badge,
 * AI assistant, user menu (theme, density) and sign-out. `navItems` are the current module's screens (for the palette); children render in a context toolbar below.
 */
export default function ShellBar({ title, children, onMenu, navItems = [], menuOpen }) {
  const { me, logout, can } = useAuth();
  const ai = useAiPanel();
  const loc = useLocation();
  const theme = useTheme(); const density = useDensity();
  const recent = useRecent();
  const [paletteOpen, setPaletteOpen] = useState(false);
  const mods = useQuery(() => (paletteOpen ? platform.modules() : Promise.resolve(null)), [paletteOpen]);
  const inbox = useQuery(() => (can('workflow.inbox.read') ? workflow.inbox() : Promise.resolve([])), [me?.userId]);
  const pending = Array.isArray(inbox.data) ? inbox.data.length : 0;
  const [tick, setTick] = useState(0);
  const notes = useQuery(() => (can('notify.inbox.read') ? notify.count() : Promise.resolve(null)), [me?.userId, loc.pathname, tick]);
  const unread = notes.data?.enabled ? notes.data.unread : 0;
  const toast = useToast();
  const seen = useRef(null);
  // PLATFORM-117: the count is asked for again every minute while the tab is visible, and a toast says so when something new arrived.
  useEffect(() => {
    if (!can('notify.inbox.read')) return undefined;
    const h = setInterval(() => { if (!document.hidden) setTick((t) => t + 1); }, POLL_MS);
    return () => clearInterval(h);
  }, [me?.userId]);
  useEffect(() => {
    if (!notes.data) return;
    const n = arrivals(seen.current, unread);
    seen.current = unread;
    if (n > 0) toast.push({ tone: 'info', title: 'New notification', message: arrivalMessage(n) });
  }, [notes.data, unread]);

  useEffect(() => {
    const k = (e) => { if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') { e.preventDefault(); setPaletteOpen((o) => !o); } };
    document.addEventListener('keydown', k);
    return () => document.removeEventListener('keydown', k);
  }, []);

  const items = useMemo(() => {
    const out = [];
    navItems.forEach(([to, label]) => out.push({ id: `nav${to}`, title: label, group: title ?? 'This module', to, icon: 'list', rank: 30 }));
    DASHBOARDS.filter((d) => canSeeDashboard(d, can)).forEach((d) => out.push({ id: `dash-${d.id}`, title: d.title, group: 'Dashboards', to: d.path, icon: d.icon, keywords: d.keywords, rank: 20 }));
    (mods.data ?? []).forEach((m) => out.push({ id: `mod-${m.id}`, title: m.name, group: 'Modules', to: m.route, icon: moduleIcon(m.id), keywords: m.description, rank: 10 }));
    if (me?.adminConsole) ADMIN_SECTIONS.filter(([, , p]) => can(p)).forEach(([to, label]) => out.push({ id: `adm${to}`, title: label, group: 'Admin Console', to, icon: 'settings', rank: 0 }));
    recent.filter((r) => r.path !== loc.pathname).slice(0, 6).forEach((r) => out.push({ id: `rec${r.path}`, title: r.title, group: 'Recent', to: r.path, icon: 'clock', hint: r.sub, rank: 25 }));
    if (can('workflow.inbox.read')) out.push({ id: 'act-appr', title: 'Approvals', group: 'Actions', to: '/approvals', icon: 'check-circle', hint: pending ? `${pending} waiting` : undefined, rank: 5 });
    out.push({ id: 'act-home', title: 'Launchpad (all modules)', group: 'Actions', to: '/', icon: 'grid', rank: 5 });
    out.push({ id: 'act-theme', title: `Switch theme (now ${THEME_LABEL[theme]})`, group: 'Actions', icon: 'sun', run: () => setTheme(THEMES[(THEMES.indexOf(theme) + 1) % THEMES.length]), keywords: 'dark light appearance', rank: 1 });
    out.push({ id: 'act-density', title: `Switch density (now ${density})`, group: 'Actions', icon: 'columns', run: () => setDensity(density === 'cozy' ? 'compact' : 'cozy'), keywords: 'compact cozy spacing', rank: 1 });
    if (can('ai.copilot.use')) out.push({ id: 'act-ai', title: 'Open AI assistant', group: 'Actions', icon: 'sparkles', run: ai.toggle, rank: 1 });
    out.push({ id: 'act-prefs', title: 'My preferences (time zone, formats)', group: 'Actions', to: '/preferences', icon: 'settings', rank: 1 });
    out.push({ id: 'act-out', title: 'Sign out', group: 'Actions', icon: 'logout', run: logout, rank: 0 });
    return out;
  }, [navItems, title, mods.data, me, recent, loc.pathname, pending, theme, density]);   // eslint-disable-line react-hooks/exhaustive-deps

  return (
    <>
      <header className="shell-bar" role="banner">
        <div className="shell-row">
          {onMenu && <button type="button" className="btn icon ghost shell-menu" onClick={onMenu} aria-label="Toggle navigation" aria-expanded={!!menuOpen}><Icon name="menu" size={20} /></button>}
          <Link to="/" className="shell-brand" aria-label="AlphaVyne home"><span className="brand-mark" aria-hidden="true">AV</span><span className="brand-name">AlphaVyne</span></Link>
          {title && <><span className="shell-sep" aria-hidden="true" /><strong className="crumb shell-title">{title}</strong></>}
          <button type="button" className="shell-search" onClick={() => setPaletteOpen(true)} aria-label="Search and commands" aria-keyshortcuts="Control+K">
            <Icon name="search" size={16} /><span className="shell-search-text">Search modules, screens, actions</span><kbd className="kbd">Ctrl K</kbd>
          </button>
          <div className="spacer" />
          <nav className="shell-nav" aria-label="Global"><Link to="/" className="btn ghost shell-link" aria-label="All modules"><Icon name="grid" size={16} /><span className="shell-label">All modules</span></Link>
          {can('workflow.inbox.read') && (
            <Link to="/approvals" className="btn ghost shell-link approvals-link"><Icon name="check-circle" size={16} /><span className="shell-label">Approvals</span>{pending > 0 && <span className="icon-badge static" aria-hidden="true">{pending}</span>}</Link>
          )}
          {notes.data?.enabled && (
            <Link to="/notifications" className="btn ghost shell-link" aria-label={unread > 0 ? `Notifications, ${unread} unread` : 'Notifications'}><Icon name="bell" size={16} /><span className="shell-label">Notifications</span>{unread > 0 && <span className="icon-badge static" aria-hidden="true">{unreadBadge(unread)}</span>}</Link>
          )}
          </nav>
          {pending > 0 && <span className="sr-only" role="status">{`${pending} approval${pending === 1 ? '' : 's'} waiting for you`}</span>}
          {can('ai.copilot.use') && <button type="button" className="btn shell-ai" onClick={ai.toggle} aria-pressed={ai.open} aria-label="AI assistant"><Icon name="sparkles" size={16} /><span>AI assistant</span></button>}
          <span className="shell-who small" data-testid="whoami">{me.displayName} ({me.username})</span>
          <Popover buttonClass="btn ghost shell-user" ariaLabel="User menu" buttonContent={<span className="avatar" aria-hidden="true">{initials(me.displayName)}</span>}>
            {() => (
              <div className="user-menu">
                <div className="user-menu-head"><span className="avatar lg" aria-hidden="true">{initials(me.displayName)}</span><div><strong>{me.displayName}</strong><div className="muted small">{me.username}</div></div></div>
                <div className="user-menu-group" role="group" aria-label="Theme">
                  <div className="menu-label">Theme</div>
                  <div className="seg">{THEMES.map((t) => <button key={t} type="button" aria-pressed={theme === t} onClick={() => setTheme(t)}><Icon name={THEME_ICON[t]} size={14} /> {THEME_LABEL[t]}</button>)}</div>
                </div>
                <div className="user-menu-group" role="group" aria-label="Density">
                  <div className="menu-label">Density</div>
                  <div className="seg">{DENSITIES.map((d) => <button key={d} type="button" aria-pressed={density === d} onClick={() => setDensity(d)}>{d === 'cozy' ? 'Cozy' : 'Compact'}</button>)}</div>
                </div>
                <div className="menu-hint small muted">Theme and density are kept in this browser. <Link to="/preferences">Language, time zone and formats</Link> are kept on your account.</div>
              </div>
            )}
          </Popover>
          <button type="button" className="btn ghost shell-signout" onClick={logout}><Icon name="logout" size={16} /><span className="shell-label">Sign out</span></button>
        </div>
        {children && <div className="shell-context" role="group" aria-label="View settings">{children}</div>}
      </header>
      <CommandPalette open={paletteOpen} onClose={() => setPaletteOpen(false)} items={items} />
    </>
  );
}
