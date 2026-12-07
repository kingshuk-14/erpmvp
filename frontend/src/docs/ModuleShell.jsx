import { NavLink, Outlet } from 'react-router-dom';
import { useAuth } from '../platform/Auth.jsx';
import TopBar from '../platform/TopBar.jsx';

/** Sidebar + top bar of a module. `nav` entries: [path, label, permission, exact?]; entries the user cannot use are hidden (the API enforces it anyway). */
export default function ModuleShell({ title, tag, nav }) {
  const { can } = useAuth();
  return (
    <div className="shell">
      <aside className="sidebar">
        <div className="brand"><div className="brand-mark">AV</div><div><div className="brand-name">AlphaVyne</div><div className="brand-tag">The AI-Native ERP</div></div></div>
        <nav aria-label={title}>
          <div className="nav-title">{title}</div>
          {nav.filter(([, , perm]) => !perm || can(perm)).map(([to, label, , end]) => (
            <NavLink key={to} to={to} end={!!end} className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>{label}</NavLink>
          ))}
        </nav>
        <div className="sidebar-foot">{tag}</div>
      </aside>
      <div className="main"><TopBar title={title} /><main className="content"><Outlet /></main></div>
    </div>
  );
}
