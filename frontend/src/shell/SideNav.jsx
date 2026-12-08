import { useMemo, useState } from 'react';
import { NavLink } from 'react-router-dom';
import Icon from '../components/Icon.jsx';
import { iconFor } from './navIcons.js';

/**
 * Side navigation. Entries: [path, label, permission?, exact?, icon?, group?] (already filtered by permission). Entries sharing a `group` are shown under a collapsible heading.
 * Collapsed rail shows icons only (the label stays as the accessible name and tooltip). A "Find in menu" box appears for long menus.
 */
export default function SideNav({ title, tag, items, collapsed, onToggleCollapse, mobileOpen, onNavigate }) {
  const [q, setQ] = useState('');
  const [closed, setClosed] = useState({});
  const shown = useMemo(() => (q ? items.filter((i) => i[1].toLowerCase().includes(q.toLowerCase())) : items), [items, q]);
  const groups = useMemo(() => {
    const order = []; const m = new Map();
    shown.forEach((i) => { const g = i[5] ?? ''; if (!m.has(g)) { m.set(g, []); order.push(g); } m.get(g).push(i); });
    return order.map((g) => ({ name: g, items: m.get(g) }));
  }, [shown]);
  const link = ([to, label, , end, icon]) => (
    <li key={to}>
      <NavLink to={to} end={!!end} className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`} title={collapsed ? label : undefined} onClick={onNavigate}>
        <Icon name={icon ?? iconFor(label)} size={18} /><span className="nav-text">{label}</span>
      </NavLink>
    </li>
  );
  return (
    <aside className={`side-nav${collapsed ? ' collapsed' : ''}${mobileOpen ? ' open' : ''}`} id="side-nav">
      <nav aria-label={title}>
        {items.length > 10 && !collapsed && (
          <div className="nav-find"><Icon name="search" size={14} /><input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Find in menu" aria-label="Find in menu" /></div>
        )}
        {groups.map((g) => {
          const isClosed = g.name && closed[g.name] && !q;
          return (
            <div className="nav-group" key={g.name || 'main'}>
              {g.name ? (
                <button type="button" className="nav-title nav-group-toggle" aria-expanded={!isClosed} onClick={() => setClosed((c) => ({ ...c, [g.name]: !c[g.name] }))}>
                  <span>{g.name}</span><Icon name={isClosed ? 'chevron-right' : 'chevron-down'} size={12} />
                </button>
              ) : <div className="nav-title">{title}</div>}
              {!isClosed && <ul className="nav-list">{g.items.map(link)}</ul>}
            </div>
          );
        })}
        {shown.length === 0 && <div className="nav-empty small muted">{items.length ? 'No match.' : 'No sections available.'}</div>}
      </nav>
      <div className="nav-foot">
        {tag && !collapsed && <div className="nav-tag small muted">{tag}</div>}
        <button type="button" className="btn ghost sm nav-collapse" onClick={onToggleCollapse} aria-label={collapsed ? 'Expand navigation' : 'Collapse navigation'} title={collapsed ? 'Expand navigation' : 'Collapse navigation'}>
          <Icon name={collapsed ? 'chevrons-right' : 'chevrons-left'} size={16} />{!collapsed && <span>Collapse</span>}
        </button>
      </div>
    </aside>
  );
}
