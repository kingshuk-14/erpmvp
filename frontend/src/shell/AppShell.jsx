import { useEffect, useMemo, useState } from 'react';
import { Outlet, useLocation } from 'react-router-dom';
import { Breadcrumbs } from '../components/Nav.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { pushRecent, setNavCollapsed, useNavCollapsed } from '../platform/prefs.js';
import ShellBar from './ShellBar.jsx';
import SideNav from './SideNav.jsx';
import { buildCrumbs, matchNav } from './navLogic.js';

/**
 * Application shell used by every module: skip link, shell bar, side navigation (collapsible; a drawer on phones), breadcrumbs and the <main> landmark.
 *   module = { title, root }       nav = [[path, label, permission?, exact?, icon?, group?]]       toolbar = controls shown under the shell bar (company code, fiscal year ...)
 * Renders `children`, or <Outlet/> when there are none (layout routes).
 */
export default function AppShell({ module, nav, tag, toolbar, children }) {
  const { can } = useAuth();
  const loc = useLocation();
  const collapsed = useNavCollapsed();
  const [mobileOpen, setMobileOpen] = useState(false);
  const items = useMemo(() => nav.filter(([, , perm]) => !perm || can(perm)), [nav, can]);
  const current = matchNav(items, loc.pathname);
  const crumbs = useMemo(() => buildCrumbs(module, items, loc.pathname), [module, items, loc.pathname]);
  useEffect(() => { setMobileOpen(false); }, [loc.pathname]);
  useEffect(() => { if (current) { pushRecent(loc.pathname, current[1], module.title); document.title = `${current[1]} · ${module.title} · AlphaVyne`; } else document.title = `${module.title} · AlphaVyne`; }, [loc.pathname]);   // eslint-disable-line react-hooks/exhaustive-deps
  const menu = () => { if (window.matchMedia?.('(max-width: 900px)').matches) setMobileOpen((o) => !o); else setNavCollapsed(!collapsed); };
  return (
    <div className={`app-shell${collapsed ? ' nav-collapsed' : ''}`}>
      <a className="skip-link" href="#main" onClick={(e) => { e.preventDefault(); document.getElementById('main')?.focus(); }}>Skip to main content</a>
      <ShellBar title={module.title} onMenu={menu} menuOpen={mobileOpen} navItems={items}>{toolbar}</ShellBar>
      <div className="app-body">
        <SideNav title={module.title} tag={tag} items={items} collapsed={collapsed} onToggleCollapse={() => setNavCollapsed(!collapsed)} mobileOpen={mobileOpen} onNavigate={() => setMobileOpen(false)} />
        {mobileOpen && <div className="nav-backdrop" onClick={() => setMobileOpen(false)} aria-hidden="true" />}
        <main id="main" className="content" tabIndex={-1}>
          <Breadcrumbs items={crumbs} />
          {children ?? <Outlet />}
        </main>
      </div>
    </div>
  );
}
