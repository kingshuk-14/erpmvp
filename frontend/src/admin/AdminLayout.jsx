import { NavLink, Outlet } from 'react-router-dom';
import { useAuth } from '../platform/Auth.jsx';
import TopBar from '../platform/TopBar.jsx';

// [path, label, permission needed to see the section]
export const ADMIN_SECTIONS = [
  ['/admin/organisation', 'Organisation', 'org.unit.read'],
  ['/admin/users', 'Users & roles', 'iam.user.read'],
  ['/admin/security', 'Security policy', 'iam.policy.read'],
  ['/admin/ai', 'AI settings', 'ai.settings.read'],
  ['/admin/numbering', 'Number ranges', 'numbering.range.read'],
  ['/admin/masterdata', 'Master data', 'masterdata.business_partner.read'],
  ['/admin/finance', 'Finance setup', 'fi.company.read'],
  ['/admin/determination', 'Account determination', 'fi.determination.read'],
  ['/admin/modules', 'Module configuration', 'config.reference.read'],
  ['/admin/config-items', 'Configuration items', 'config.item.read'],
  ['/admin/chains', 'Approval chains', 'workflow.chain.read'],
  ['/admin/sod', 'Segregation of duties', 'iam.sod.read'],
  ['/admin/audit', 'Audit log', 'audit.event.read'],
  ['/admin/import', 'CSV import', 'masterdata.import.run'],
  ['/admin/migration', 'Data migration', 'migration.import.read'],
];

export default function AdminLayout() {
  const { can } = useAuth();
  const visible = ADMIN_SECTIONS.filter(([, , p]) => can(p));
  return (
    <div className="shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-mark">AV</div>
          <div><div className="brand-name">Admin Console</div><div className="brand-tag">Configuration is data</div></div>
        </div>
        <nav aria-label="Admin sections">
          <div className="nav-title">Configuration</div>
          {visible.map(([to, label]) => (
            <NavLink key={to} to={to} className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>{label}</NavLink>
          ))}
          {visible.length === 0 && <div className="nav-link disabled">No sections available</div>}
        </nav>
        <div className="sidebar-foot">Changes are audited. Seed values are labelled demo.</div>
      </aside>
      <div className="main">
        <TopBar title="Admin Console" />
        <main className="content"><Outlet /></main>
      </div>
    </div>
  );
}
