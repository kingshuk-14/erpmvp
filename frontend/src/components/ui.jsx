import { formatAccounting, formatMoney } from '../modules/finance/money.js';
import { StatusChip } from './Kpi.jsx';
import { SkeletonBlock } from './States.jsx';

// The shared building blocks of the design system are re-exported here so pages can import everything from one place.
export { Button, IconButton } from './Button.jsx';
export { default as Icon } from './Icon.jsx';
export { KpiTile, StatusChip, ObjectHeader } from './Kpi.jsx';
export { Skeleton, SkeletonTable, SkeletonBlock, EmptyState, ErrorState, NotConfigured } from './States.jsx';
export { Tabs, TabPanel, Breadcrumbs, Pagination, FilterBar } from './Nav.jsx';
export { Dialog, Drawer, Popover } from './Overlays.jsx';
export { FormField } from './Form.jsx';
export { default as DataTable } from './DataTable.jsx';
export { useToast } from './Toast.jsx';

export const PageHeader = ({ title, subtitle, actions }) => (
  <div className="page-header">
    <div><h1>{title}</h1>{subtitle && <p className="muted">{subtitle}</p>}</div>
    {actions && <div className="page-actions">{actions}</div>}
  </div>
);

export const Card = ({ title, children, right, className = '' }) => (
  <section className={`card ${className}`}>
    {(title || right) && <header className="card-head"><h2>{title}</h2>{right}</header>}
    {children}
  </section>
);

export const Stat = ({ label, value, hint, tone }) => (
  <div className={`stat ${tone ?? ''}`}>
    <div className="stat-label">{label}</div>
    <div className="stat-value num">{value}</div>
    {hint && <div className="stat-hint">{hint}</div>}
  </div>
);

/** Legacy name of StatusChip; tones gray|green|red|orange|brown|maroon keep working. */
export const Badge = ({ tone = 'gray', children, title }) => <StatusChip tone={tone} title={title}>{children}</StatusChip>;

export const Amt = ({ v, plain }) => <span className="num">{plain ? formatMoney(v) : formatAccounting(v)}</span>;

export const Errors = ({ errors, title = 'Cannot save' }) =>
  errors?.length ? (
    <div className="alert error" role="alert">
      <strong>{title}</strong>
      <ul>{errors.map((e) => <li key={e}>{e}</li>)}</ul>
    </div>
  ) : null;

export const Empty = ({ children }) => <div className="empty">{children}</div>;
export const Loading = () => <SkeletonBlock lines={3} />;

/** Wraps a useQuery result: shows loading / error states, otherwise renders children(data). */
export function Async({ q, children }) {
  if (q.error && !q.data) return <Errors errors={q.error.errors ?? [String(q.error)]} title="Could not load data" />;
  if (!q.data) return <Loading />;
  return children(q.data);
}

// Grouped <select> of postable accounts. `accounts` is the array returned by the API.
export function AccountSelect({ accounts, value, onChange, id }) {
  const groups = accounts.filter((a) => a.group).sort((a, b) => a.code.localeCompare(b.code));
  return (
    <select id={id} value={value} onChange={(e) => onChange(e.target.value)}>
      <option value="">Select account…</option>
      {groups.map((g) => {
        const kids = accounts.filter((a) => a.parent === g.code && a.active).sort((a, b) => a.code.localeCompare(b.code));
        return kids.length ? (
          <optgroup key={g.code} label={g.name}>
            {kids.map((a) => <option key={a.code} value={a.code}>{a.code} · {a.name}</option>)}
          </optgroup>
        ) : null;
      })}
    </select>
  );
}
